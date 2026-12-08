#pragma once

#include <cerrno>
#include <cstddef>
#include <cstdint>
#include <cstring>
#include <limits>
#include <string>

#include <fcntl.h>
#include <sys/mman.h>
#include <sys/stat.h>
#include <unistd.h>

namespace ffnn {

// Read-only, private mapping for NCNN model weights. NCNN's DataReaderFromMemory can
// reference aligned FP16/FP32 weight blocks directly, so the Net must be destroyed before
// this mapping is released. Keep this owner declared BEFORE the Net in its owner struct.
class MappedFile {
 public:
  MappedFile() = default;
  ~MappedFile() { reset(); }

  MappedFile(const MappedFile&) = delete;
  MappedFile& operator=(const MappedFile&) = delete;
  MappedFile(MappedFile&&) = delete;
  MappedFile& operator=(MappedFile&&) = delete;

  bool openReadOnly(const std::string& path, std::string& error) {
    reset();

    const int fd = ::open(path.c_str(), O_RDONLY);
    if (fd < 0) {
      error = "open " + path + ": " + std::strerror(errno);
      return false;
    }

    struct stat info {};
    if (::fstat(fd, &info) != 0) {
      const int saved = errno;
      ::close(fd);
      error = "fstat " + path + ": " + std::strerror(saved);
      return false;
    }
    if (!S_ISREG(info.st_mode) || info.st_size <= 0) {
      ::close(fd);
      error = "not a non-empty regular model file: " + path;
      return false;
    }

    const std::uintmax_t fileBytes = static_cast<std::uintmax_t>(info.st_size);
    if (fileBytes > static_cast<std::uintmax_t>(std::numeric_limits<std::size_t>::max())) {
      ::close(fd);
      error = "model file is too large to map: " + path;
      return false;
    }

    const std::size_t length = static_cast<std::size_t>(fileBytes);
    void* address = ::mmap(nullptr, length, PROT_READ, MAP_PRIVATE, fd, 0);
    const int mapError = errno;
    ::close(fd);

    if (address == MAP_FAILED) {
      error = "mmap " + path + ": " + std::strerror(mapError);
      return false;
    }

    // NCNN's reference-backed model weights require at least 32-bit alignment.
    if ((reinterpret_cast<std::uintptr_t>(address) & 3u) != 0u) {
      ::munmap(address, length);
      error = "mapped model address is not 32-bit aligned: " + path;
      return false;
    }

    address_ = address;
    length_ = length;
    error.clear();
    return true;
  }

  void reset() noexcept {
    if (address_ != MAP_FAILED) {
      ::munmap(address_, length_);
      address_ = MAP_FAILED;
      length_ = 0;
    }
  }

  bool isOpen() const noexcept { return address_ != MAP_FAILED; }

  const unsigned char* data() const noexcept {
    return address_ == MAP_FAILED
        ? nullptr
        : static_cast<const unsigned char*>(address_);
  }

  std::size_t size() const noexcept { return length_; }

 private:
  void* address_ = MAP_FAILED;
  std::size_t length_ = 0;
};

}  // namespace ffnn
