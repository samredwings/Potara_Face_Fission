#include "ffjni_guard.h"

#include <cassert>
#include <new>
#include <stdexcept>
#include <string>

int main() {
  std::string error;

  const int normal = ffjni::guarded(
      error, "normal",
      []() -> int { return 42; },
      []() -> int { return -1; });
  assert(normal == 42);
  assert(error.empty());

  const int allocation = ffjni::guarded(
      error, "allocation",
      []() -> int { throw std::bad_alloc(); },
      []() -> int { return -7; });
  assert(allocation == -7);
  assert(error == "allocation: out of memory");

  const int standard = ffjni::guarded(
      error, "standard",
      []() -> int { throw std::runtime_error("bad tensor shape"); },
      []() -> int { return -8; });
  assert(standard == -8);
  assert(error == "standard: bad tensor shape");

  const int unknown = ffjni::guarded(
      error, "unknown",
      []() -> int { throw 17; },
      []() -> int { return -9; });
  assert(unknown == -9);
  assert(error == "unknown: unknown native error");

  const int failedFallback = ffjni::guarded(
      error, "fallback",
      []() -> int { throw std::runtime_error("primary failed"); },
      []() -> int { throw std::runtime_error("fallback failed"); });
  assert(failedFallback == 0);
  assert(error.empty());

  ffjni::guardedVoid(error, "void-standard", []() {
    throw std::runtime_error("void failure");
  });
  assert(error == "void-standard: void failure");

  ffjni::guardedVoid(error, "void-unknown", []() {
    throw 3;
  });
  assert(error == "void-unknown: unknown native error");

  return 0;
}
