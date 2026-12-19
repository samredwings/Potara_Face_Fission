# Potara Face Fission Remote API

The API listens on port `8760`. It can run on loopback for clients on the phone or
through `adb forward`, or bind to the LAN when the user explicitly enables that
option in Settings.

## Loopback

Loopback mode accepts requests without a session token. It validates the `Host`
header against the local loopback names/addresses.

For USB forwarding:

```sh
adb forward tcp:8760 tcp:8760
curl http://127.0.0.1:8760/health
```

## LAN mode

Every LAN server start creates a new cryptographically random 256-bit session
token. The active token is shown in Settings beside the LAN URL and can be copied
there. Restarting the service invalidates the old token.

Send the token in `X-Auth-Token` on every protected request. The request `Host`
must be the phone's local interface address on port `8760`. Every `POST` must
also include an `Origin` matching the same `http://host:8760` authority. Browsers
send this header automatically for same-origin requests; command-line clients
must set it explicitly.

```sh
export POTARA_API_URL='http://192.168.1.20:8760'
export POTARA_API_TOKEN='copy-the-current-token-from-Settings'

curl \
  -H "X-Auth-Token: $POTARA_API_TOKEN" \
  -H "Origin: $POTARA_API_URL" \
  -F file=@source.jpg \
  "$POTARA_API_URL/source"
```

`GET /` remains public so the browser interface can load and ask for the token.
An unauthenticated `GET /health` returns only `{"ok":true}`; detailed device and
model status requires the token. All other LAN API routes require the token.

The LAN API uses cleartext HTTP, not TLS. The token protects against unauthenticated
network peers but does not protect it from an observer who can read traffic on the
same network. Enable LAN mode only on a trusted network and stop the service when
finished.

## Request limits and connection handling

The phone accepts two active request workers and keeps at most eight additional
connections queued. Further concurrent connections are closed rather than being
allowed to grow an unbounded work queue. Only one `/swap_video` upload/swap may be
active at a time; a competing video request is rejected immediately with `503`
before its body is read, leaving a worker available for `/health` and short requests.
Connections are also subject to a per-address token bucket (20-request burst, refilling
at 2 requests/second); excess requests receive `429 Too Many Requests`. The limiter
tracks at most 256 source addresses and expires entries idle for 60 seconds. HTTP request headers have a 10-second
absolute deadline (a client cannot keep a worker alive indefinitely by sending one
byte periodically); a header timeout returns `408 Request Timeout`. After valid
headers, the body read uses the documented 120-second socket timeout.

`POST /source` and `POST /swap` accept raw encoded image bodies up to 64 MiB, then
check decoded image dimensions in the ImageDecoder header callback before bitmap
allocation. Frames above the 16-megapixel decoded budget are rejected with HTTP 413.
`POST /swap_video` streams up to 256 MiB to a unique app-private temporary file
without holding the whole upload in heap memory; insufficient disk headroom returns
HTTP 507.
