#pragma once

#include <exception>
#include <new>
#include <string>

namespace ffjni {

// Error reporting must never throw while handling the original native exception.
inline void setErrorNoThrow(std::string& error, const char* operation,
                            const char* detail) noexcept {
  try {
    error.assign(operation && *operation ? operation : "JNI");
    if (detail && *detail) {
      error.append(": ");
      error.append(detail);
    }
  } catch (...) {
    error.clear();
  }
}

template <typename Fn, typename Fail>
auto guarded(std::string& error, const char* operation, Fn&& fn, Fail&& fail) noexcept
    -> decltype(fn()) {
  using Result = decltype(fn());
  try {
    return fn();
  } catch (const std::bad_alloc&) {
    setErrorNoThrow(error, operation, "out of memory");
  } catch (const std::exception& exception) {
    setErrorNoThrow(error, operation, exception.what());
  } catch (...) {
    setErrorNoThrow(error, operation, "unknown native error");
  }

  try {
    return fail();
  } catch (...) {
    error.clear();
    return Result{};
  }
}

template <typename Fn>
void guardedVoid(std::string& error, const char* operation, Fn&& fn) noexcept {
  try {
    fn();
  } catch (const std::bad_alloc&) {
    setErrorNoThrow(error, operation, "out of memory");
  } catch (const std::exception& exception) {
    setErrorNoThrow(error, operation, exception.what());
  } catch (...) {
    setErrorNoThrow(error, operation, "unknown native error");
  }
}

}  // namespace ffjni
