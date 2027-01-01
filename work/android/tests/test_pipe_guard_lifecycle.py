"""Regression checks for exception-safe ownership of the shared native-pipeline permit."""
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[1]
MAIN = ROOT / "app/src/main/java/com/potara/facefission/MainActivity.kt"
PLAYER = ROOT / "app/src/main/java/com/potara/facefission/LivePlayer.kt"
MODEL_PATHS = ROOT / "app/src/main/java/com/potara/facefission/ModelPaths.kt"


class PipeGuardLifecycleTests(unittest.TestCase):
    def test_preview_refresh_enters_finally_before_any_suspendable_or_native_work(self):
        source = MAIN.read_text(encoding="utf-8")
        marker = "private fun refreshSwapped(force: Boolean, performSwap: Boolean = !opts.swapsFace) {"
        self.assertIn(marker, source)
        body = source.split(marker, 1)[1].split("\n    private fun ", 1)[0]

        acquire = body.index('PipeGuard.acquire("preview", 4000)')
        finally_at = body.index("} finally {", acquire)
        try_at = body.index("try {", acquire)
        self.assertLess(try_at, body.index("previews.applyOptions(opts)"))
        self.assertLess(try_at, body.index("previews.applyVoice("))
        self.assertGreater(finally_at, try_at)
        self.assertIn("PipeGuard.release()", body[finally_at:])

    def test_live_start_cleans_permit_when_setup_throws_or_is_cancelled(self):
        source = MAIN.read_text(encoding="utf-8")
        body = source.split("private fun startLive() {", 1)[1].split("\n    private fun stopLive()", 1)[0]
        acquire = body.index('PipeGuard.acquire("live", 5000)')
        try_at = body.index("try {", acquire)
        setup = body.index("withContext(Dispatchers.Default)", acquire)
        finally_at = body.index("} finally {", try_at)
        self.assertLess(try_at, setup)
        cleanup = body[finally_at:]
        self.assertIn("if (!liveOwnsPipeline)", cleanup)
        self.assertIn("NativePipe.release()", cleanup)
        self.assertIn("PipeGuard.release()", cleanup)
        self.assertIn("liveOwnsPipeline = true", body)

    def test_player_start_cleans_permit_when_setup_throws_or_is_cancelled(self):
        source = MAIN.read_text(encoding="utf-8")
        body = source.split("private fun startPlayer() {", 1)[1].split("\n    /**", 1)[0]
        acquire = body.index('PipeGuard.acquire("player", 5000)')
        try_at = body.index("try {", acquire)
        setup = body.index("withContext(Dispatchers.Default)", acquire)
        finally_at = body.index("} finally {", try_at)
        self.assertLess(try_at, setup)
        cleanup = body[finally_at:]
        self.assertIn("if (!playerOwnsPipeline)", cleanup)
        self.assertIn("player.stop()", cleanup)
        self.assertIn("NativePipe.release()", cleanup)
        self.assertIn("PipeGuard.release()", cleanup)
        self.assertIn("playerOwnsPipeline = true", body)

    def test_live_player_stop_waits_for_the_pump_to_exit_before_returning(self):
        source = PLAYER.read_text(encoding="utf-8")
        body = source.split("fun stop() {", 1)[1].split("// ------------------------------------------------------------------ the pump", 1)[0]
        self.assertIn("while (pump.isAlive)", body,
                      "a timed-out join must fall through to an actual thread drain")
        self.assertIn("try { pump.join() }", body,
                      "NativePipe must not be released until the player thread actually exits")
        self.assertLess(body.index("while (pump.isAlive)"), body.index("thread = null"))
        self.assertLess(body.index("thread = null"), body.index("audio?.release()"))

    def test_player_teardown_releases_native_pipeline_only_after_pump_stop(self):
        source = MAIN.read_text(encoding="utf-8")
        body = source.split("private fun stopPlayer() {", 1)[1].split("\n    /**", 1)[0]
        self.assertLess(body.index("player.stop()"), body.index("NativePipe.release()"))
        self.assertLess(body.index("NativePipe.release()"), body.index("PipeGuard.release()"))
        destroy = source.split("override fun onDestroy() {", 1)[1].split("\n    }", 1)[0]
        self.assertIn("if (playerOpen) stopPlayer()", destroy)
        self.assertNotIn("player.stop()", destroy)

    def test_runtime_policy_handlers_acquire_guard_before_native_release_and_setters(self):
        source = MAIN.read_text(encoding="utf-8")
        for name, setter in (("onForceBackend", "ModelPaths.setForcedBackend"),
                             ("onNcnnGpu", "ModelPaths.setNcnnGpu"),
                             ("onLowMemory", "ModelPaths.setLowMemory")):
            body = source.split(f"private fun {name}(", 1)[1].split("\n    }", 1)[0]
            acquire = body.index('PipeGuard.acquire("runtime-settings", 5000)')
            self.assertIn("withContext(Dispatchers.IO)", body[:acquire], name)
            release = body.index("NativePipe.release()")
            mutation = body.index(setter)
            finally_at = body.index("} finally {")
            guard_release = body.index("PipeGuard.release()", finally_at)
            self.assertLess(acquire, release, name)
            self.assertLess(acquire, mutation, name)
            self.assertGreater(guard_release, finally_at, name)

    def test_device_probe_acquires_guard_before_native_backend_probes(self):
        source = MAIN.read_text(encoding="utf-8")
        body = source.split("private fun probeDevice()", 1)[1].split(
            "private suspend fun probeDeviceLocked()", 1)[0]
        acquire = body.index('PipeGuard.acquire("device-probe", 5000)')
        self.assertIn("withContext(Dispatchers.IO)", body[:acquire])
        self.assertLess(acquire, body.index("probeDeviceLocked()"))
        self.assertIn("PipeGuard.release()", body)
        locked = source.split("private suspend fun probeDeviceLocked()", 1)[1].split(
            "private fun modelSizeMb", 1)[0]
        self.assertIn("NativePipe.probeDeviceInfo", locked)
        self.assertIn("NativePipe.probeFp16", locked)

    def test_adb_selftest_owns_the_global_pipeline_permit_until_native_release(self):
        source = MAIN.read_text(encoding="utf-8")
        body = source.split("private fun selfTest(", 1)[1].split("\n    }\n}", 1)[0]
        acquire = body.index('PipeGuard.acquire("selftest", 5000)')
        runtime_probe = body.index("ModelPaths.backend(this@MainActivity)")
        release = body.rindex("NativePipe.release()")
        guard_release = body.rindex("PipeGuard.release()")
        self.assertLess(acquire, runtime_probe)
        self.assertLess(release, guard_release)

    def test_modelpaths_apply_is_idempotent_and_does_not_probe_on_the_caller_thread(self):
        source = MODEL_PATHS.read_text(encoding="utf-8")
        body = source.split("fun apply(ctx: Context)", 1)[1].split("\n    /**", 1)[0]
        self.assertIn("val desired = nativeConfig(ctx)", body)
        self.assertIn("if (appliedNativeConfig == desired) return", body)
        self.assertLess(body.index("if (appliedNativeConfig == desired) return"),
                        body.index("NativePipe.setForcedBackend"))
        self.assertNotIn("backend(ctx)", body)
        self.assertNotIn("tierChain(ctx)", body)

    def test_model_presence_probes_are_deferred_to_io_unless_caller_owns_guard(self):
        source = MAIN.read_text(encoding="utf-8")
        body = source.split("private fun refreshModelsMissing(", 1)[1].split(
            "private fun refusedTierNote()", 1)[0]
        guarded = body.index("if (guarded)")
        launch = body.index("lifecycleScope.launch(Dispatchers.IO)")
        read = body.index("val absent = withContext(Dispatchers.Default) { read() }")
        acquire = body.index('PipeGuard.acquire("model-presence", 5000)')
        self.assertLess(guarded, launch)
        self.assertLess(launch, acquire)
        self.assertLess(acquire, read)

    def test_hosted_manifest_reads_native_tier_chain_under_guard_then_releases_before_network(self):
        source = MAIN.read_text(encoding="utf-8")
        body = source.split("private fun refreshHostedFiles()", 1)[1].split(
            "// ------------------------------------------------------------------ remote API", 1)[0]
        acquire = body.index('PipeGuard.acquire("model-manifest", 5000)')
        backend = body.index("ModelPaths.backend(this@MainActivity)")
        tier = body.index("ModelPaths.tierChain(this@MainActivity)")
        release = body.index("PipeGuard.release()")
        manifest = body.index("ModelDownload.manifestFor(backend,")
        self.assertLess(acquire, backend)
        self.assertLess(backend, tier)
        self.assertLess(tier, release)
        self.assertLess(release, manifest)

    def test_model_download_resolves_backend_and_tier_chain_under_guard(self):
        source = MAIN.read_text(encoding="utf-8")
        body = source.split("private fun beginDownload()", 1)[1].split(
            "// ------------------------------------------------------------------ models", 1)[0]
        acquire = body.index('PipeGuard.acquire("model-download", 5000)')
        backend = body.index("ModelPaths.backend(this@MainActivity)")
        tier = body.index("ModelPaths.tierChain(this@MainActivity)")
        release = body.index("PipeGuard.release()")
        start = body.index("DownloadService.start(this@MainActivity, backend,")
        self.assertLess(acquire, backend)
        self.assertLess(backend, tier)
        self.assertLess(tier, release)
        self.assertLess(release, start)

    def test_oncreate_consumes_runtime_extras_after_persisting_them(self):
        source = MAIN.read_text(encoding="utf-8")
        body = source.split("override fun onCreate(", 1)[1].split(
            "override fun onNewIntent(", 1)[0]
        for key in ("backend", "unit", "lowmem"):
            self.assertIn(f'launchIntent.removeExtra("{key}")', body)

    def test_onnewintent_routes_runtime_extras_through_guarded_handlers_and_consumes_them(self):
        source = MAIN.read_text(encoding="utf-8")
        body = source.split("override fun onNewIntent(", 1)[1].split(
            "private fun onForceBackend(", 1)[0]
        self.assertIn("onForceBackend(value)", body)
        self.assertIn("onNcnnGpu(it)", body)
        self.assertIn("onLowMemory(it)", body)
        for key in ("backend", "unit", "lowmem"):
            self.assertIn(f'intent.removeExtra("{key}")', body)


if __name__ == "__main__":
    unittest.main()
