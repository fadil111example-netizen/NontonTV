// Pengukur keterjangkauan server (TCP connect + waktu respons). POSIX saja, tanpa JNI.
#pragma once

#include <algorithm>
#include <atomic>
#include <cerrno>
#include <chrono>
#include <cstring>
#include <string>
#include <thread>
#include <vector>

#include <fcntl.h>
#include <netdb.h>
#include <poll.h>
#include <sys/socket.h>
#include <sys/types.h>
#include <unistd.h>

namespace nt {

// Hasil >= 0  : waktu sambung dalam milidetik
//        -1   : timeout
//        -2   : nama host tidak ditemukan (DNS)
//        -3   : ditolak / tidak bisa dijangkau
//        -4   : parameter tidak valid
inline int tcpProbe(const std::string &host, int port, int timeoutMs) {
    using Clock = std::chrono::steady_clock;
    if (host.empty() || port <= 0 || port > 65535 || timeoutMs <= 0) return -4;

    const Clock::time_point begin = Clock::now();
    auto elapsedMs = [&begin]() {
        return static_cast<int>(
            std::chrono::duration_cast<std::chrono::milliseconds>(Clock::now() - begin).count());
    };

    struct addrinfo hints;
    std::memset(&hints, 0, sizeof(hints));
    hints.ai_family = AF_UNSPEC;
    hints.ai_socktype = SOCK_STREAM;
    struct addrinfo *result = nullptr;
    const std::string portText = std::to_string(port);
    if (getaddrinfo(host.c_str(), portText.c_str(), &hints, &result) != 0 || result == nullptr) {
        if (result != nullptr) freeaddrinfo(result);
        return -2;
    }

    int outcome = -3;
    int tried = 0;
    for (struct addrinfo *ai = result; ai != nullptr && tried < 4; ai = ai->ai_next, ++tried) {
        const int remaining = timeoutMs - elapsedMs();
        if (remaining <= 0) {
            outcome = -1;
            break;
        }
        const int fd = socket(ai->ai_family, ai->ai_socktype, ai->ai_protocol);
        if (fd < 0) continue;
        const int flags = fcntl(fd, F_GETFL, 0);
        if (flags < 0 || fcntl(fd, F_SETFL, flags | O_NONBLOCK) < 0) {
            close(fd);
            continue;
        }

        int rc = connect(fd, ai->ai_addr, ai->ai_addrlen);
        if (rc == 0) {
            const int ms = elapsedMs();
            close(fd);
            freeaddrinfo(result);
            return ms;
        }
        if (errno == EINPROGRESS) {
            struct pollfd pfd;
            pfd.fd = fd;
            pfd.events = POLLOUT;
            pfd.revents = 0;
            int pr;
            do {
                pr = poll(&pfd, 1, timeoutMs - elapsedMs() > 0 ? timeoutMs - elapsedMs() : 0);
            } while (pr < 0 && errno == EINTR);
            if (pr == 0) {
                outcome = -1;
                close(fd);
                break;
            }
            if (pr > 0) {
                int err = 0;
                socklen_t len = sizeof(err);
                if (getsockopt(fd, SOL_SOCKET, SO_ERROR, &err, &len) == 0 && err == 0) {
                    const int ms = elapsedMs();
                    close(fd);
                    freeaddrinfo(result);
                    return ms;
                }
            }
        }
        close(fd);
    }
    freeaddrinfo(result);
    return outcome;
}

// Periksa banyak server sekaligus memakai beberapa thread. Hasil searah dengan masukan (kode seperti tcpProbe).
inline std::vector<int> tcpProbeMany(const std::vector<std::string> &hosts, const std::vector<int> &ports,
                                     int timeoutMs, int workers) {
    const size_t n = std::min(hosts.size(), ports.size());
    std::vector<int> results(n, -4);
    if (n == 0) return results;

    size_t count = static_cast<size_t>(std::max(1, std::min(workers, 32)));
    count = std::min(count, n);
    std::atomic<size_t> next(0);
    auto work = [&]() {
        while (true) {
            const size_t i = next.fetch_add(1);
            if (i >= n) break;
            results[i] = tcpProbe(hosts[i], ports[i], timeoutMs);
        }
    };
    std::vector<std::thread> threads;
    threads.reserve(count);
    for (size_t t = 0; t + 1 < count; ++t) threads.emplace_back(work);
    work();  // thread pemanggil ikut bekerja
    for (std::thread &th : threads) th.join();
    return results;
}

}  // namespace nt
