#include "ffnn_mapped_file.h"

#include <cstdio>
#include <cstring>
#include <string>
#include <stdlib.h>
#include <vector>

#include <fcntl.h>
#include <sys/stat.h>
#include <unistd.h>

namespace {

bool expect(bool condition, const char* message) {
  if (!condition) std::fprintf(stderr, "FAIL: %s\n", message);
  return condition;
}

std::string makeFile(const std::vector<unsigned char>& bytes) {
  char path[] = "/tmp/potara-mmap-test-XXXXXX";
  const int fd = ::mkstemp(path);
  if (fd < 0) return {};
  size_t written = 0;
  while (written < bytes.size()) {
    const ssize_t n = ::write(fd, bytes.data() + written, bytes.size() - written);
    if (n <= 0) {
      ::close(fd);
      ::unlink(path);
      return {};
    }
    written += static_cast<size_t>(n);
  }
  ::close(fd);
  return path;
}

}  // namespace

int main() {
  bool ok = true;
  const std::vector<unsigned char> expected = {
      0x47, 0x6b, 0x30, 0x01, 0x12, 0x34, 0x56, 0x78,
      0x9a, 0xbc, 0xde, 0xf0, 0x01, 0x23, 0x45, 0x67,
  };
  const std::string path = makeFile(expected);
  ok &= expect(!path.empty(), "create a non-empty model file");

  ffnn::MappedFile mapped;
  std::string error;
  ok &= expect(mapped.openReadOnly(path, error), "map a regular model file read-only");
  ok &= expect(mapped.isOpen(), "mapped file reports open");
  ok &= expect(mapped.size() == expected.size(), "mapped byte length matches fstat");
  ok &= expect(reinterpret_cast<uintptr_t>(mapped.data()) % 4u == 0u,
               "mapping is aligned for NCNN's 32-bit model references");
  if (mapped.isOpen()) {
    ok &= expect(std::memcmp(mapped.data(), expected.data(), expected.size()) == 0,
                 "mapped contents match the original model file");
    ok &= expect(::unlink(path.c_str()) == 0, "unlink the backing path while mapped");
    ok &= expect(std::memcmp(mapped.data(), expected.data(), expected.size()) == 0,
                 "mapped contents remain readable after the file descriptor/path is gone");
  }

  mapped.reset();
  ok &= expect(!mapped.isOpen() && mapped.data() == nullptr && mapped.size() == 0,
               "reset unmaps and clears the mapping");

  const std::string emptyPath = makeFile({});
  ok &= expect(!emptyPath.empty(), "create an empty file");
  error.clear();
  ok &= expect(!mapped.openReadOnly(emptyPath, error),
               "reject an empty model file");
  ok &= expect(!error.empty() && !mapped.isOpen(),
               "empty-file failure is diagnostic and leaves no mapping");
  ::unlink(emptyPath.c_str());

  error.clear();
  ok &= expect(!mapped.openReadOnly("/tmp/potara-mmap-file-does-not-exist", error),
               "reject a missing model file");
  ok &= expect(!error.empty() && !mapped.isOpen(),
               "missing-file failure is diagnostic and leaves no mapping");

  error.clear();
  ok &= expect(!mapped.openReadOnly("/tmp", error), "reject a directory as a model file");
  ok &= expect(!error.empty() && !mapped.isOpen(),
               "non-regular-file failure is diagnostic and leaves no mapping");

  return ok ? 0 : 1;
}
