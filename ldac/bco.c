/*
 * libldacBT_bco.so: the LDAC decoder Android 13's A2DP sink looks for
 * (packages/modules/Bluetooth/system/stack/a2dp/a2dp_vendor_ldac_decoder.cc dlopens it and
 * takes the six ldac_BCO_* functions below). No 64-bit LDAC decoder exists, so this starts
 * /system/bin/zx507-ldacdec (32-bit, Sony's decoder) and hands it each packet over a
 * socketpair (proto.h). The stack calls these under its own mutex, one at a time.
 *
 * The stack sizes its audio track for 32-bit samples on LDAC
 * (A2DP_VendorGetTrackBitsPerSampleLdac returns 32), which ldac_BCO_configure passes on.
 *
 * If the helper is missing, fails to load the decoder, stalls for a second or exits, packets
 * are dropped (silence) and it is started again at most once a second. Nothing here can take
 * the Bluetooth process down: socket writes use MSG_NOSIGNAL and every read has a timeout.
 *
 * ZX507_LDACDEC (helper path) and ZX507_LDACDEC_LIB (its argument) are for tests.
 *
 * bluetooth.zx507.ldac tells the ZX507 Modes receiver page what is playing: "<sample rate>
 * <bits> <kbps> <boot time, s>" every two seconds while packets arrive, empty once the stream
 * is suspended or closed. The kbps is measured over the payload, since the phone's adaptive
 * bitrate moves it. The page ignores a value older than a few seconds, which is what a
 * Bluetooth process that died mid-stream leaves. The "bluetooth." prefix is bluetooth_prop,
 * which the Bluetooth app may set and system apps may read. It is set from the stack's own
 * calls, never from a thread of ours: the stack can dlclose this library.
 *
 * SPDX-License-Identifier: Apache-2.0
 */
#include <android/log.h>
#include <errno.h>
#include <poll.h>
#include <signal.h>
#include <spawn.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <stdio.h>
#include <sys/socket.h>
#include <sys/system_properties.h>
#include <sys/wait.h>
#include <time.h>
#include <unistd.h>

#include "proto.h"

#define HELPER "/system/bin/zx507-ldacdec"
#define TIMEOUT_MS 1000
#define PROP "bluetooth.zx507.ldac"
#define REPORT_MS 2000
#define EXPORT __attribute__((visibility("default")))
#define LOG(...) __android_log_print(ANDROID_LOG_WARN, "zx507-ldac", __VA_ARGS__)

typedef void (*decoded_data_callback_t)(uint8_t *buf, uint32_t len);

struct bco {
	decoded_data_callback_t cb;
	pid_t pid;
	int fd; /* -1 while the helper is not running */
	int32_t cfg[3];
	int configured;
	int64_t retry_ms; /* do not start the helper again before this */
	int64_t win_ms;   /* start of the bitrate window, 0: none yet */
	uint64_t win_bytes;
	char shown[PROP_VALUE_MAX]; /* what PROP was last set to */
	uint8_t pcm[ZXL_MAX_PCM];
};

static int64_t now_ms(void)
{
	struct timespec t;
	clock_gettime(CLOCK_MONOTONIC, &t);
	return (int64_t)t.tv_sec * 1000 + t.tv_nsec / 1000000;
}

static void report(struct bco *b, const char *value)
{
	if (strcmp(b->shown, value) == 0)
		return;
	if (__system_property_set(PROP, value) == 0)
		snprintf(b->shown, sizeof(b->shown), "%s", value);
}

/* Not streaming (any more): the next window starts with the next packet. */
static void idle(struct bco *b)
{
	b->win_ms = 0;
	b->win_bytes = 0;
	report(b, "");
}

static void count(struct bco *b, int32_t length)
{
	int64_t now = now_ms(), span;
	struct timespec boot;
	char value[PROP_VALUE_MAX];
	if (!b->win_ms)
		b->win_ms = now;
	b->win_bytes += (uint64_t)length;
	span = now - b->win_ms;
	if (span < REPORT_MS)
		return;
	clock_gettime(CLOCK_BOOTTIME, &boot);
	/* Bits per millisecond are kilobits per second; to the nearest 10. */
	snprintf(value, sizeof(value), "%d %d %u %lld", b->cfg[0], b->cfg[1],
		 (unsigned)((b->win_bytes * 8 / (uint64_t)span + 5) / 10 * 10),
		 (long long)boot.tv_sec);
	report(b, value);
	b->win_ms = now;
	b->win_bytes = 0;
}

static void stop(struct bco *b, const char *why)
{
	if (b->fd < 0)
		return;
	if (why)
		LOG("decoder helper: %s; packets dropped until it is back", why);
	close(b->fd);
	b->fd = -1;
	if (b->pid > 0) {
		kill(b->pid, SIGKILL);
		waitpid(b->pid, NULL, 0);
	}
	b->pid = -1;
	b->retry_ms = now_ms() + 1000;
}

static int io(struct bco *b, int sending, void *buf, size_t n)
{
	uint8_t *p = buf;
	while (n) {
		struct pollfd pfd = { b->fd, sending ? POLLOUT : POLLIN, 0 };
		ssize_t r;
		int pr = poll(&pfd, 1, TIMEOUT_MS);
		if (pr < 0 && errno == EINTR)
			continue;
		if (pr <= 0)
			return -1;
		r = sending ? send(b->fd, p, n, MSG_NOSIGNAL) : recv(b->fd, p, n, 0);
		if (r < 0 && errno == EINTR)
			continue;
		if (r <= 0)
			return -1;
		p += r;
		n -= r;
	}
	return 0;
}

/* One request and its reply. Returns the reply's status, or INT32_MIN if the helper is gone. */
static int32_t call(struct bco *b, uint32_t op, const void *data, uint32_t len, void *out,
		    uint32_t cap, uint32_t *out_len)
{
	struct zxl_req req = { op, len };
	struct zxl_rep rep;
	if (b->fd < 0)
		return INT32_MIN;
	if (io(b, 1, &req, sizeof(req)) || (len && io(b, 1, (void *)data, len)) ||
	    io(b, 0, &rep, sizeof(rep)) || rep.len > cap || (rep.len && io(b, 0, out, rep.len))) {
		stop(b, "no reply");
		return INT32_MIN;
	}
	if (out_len)
		*out_len = rep.len;
	return rep.status;
}

static int start(struct bco *b)
{
	const char *helper = getenv("ZX507_LDACDEC"), *lib = getenv("ZX507_LDACDEC_LIB");
	char *argv[] = { (char *)"zx507-ldacdec", (char *)lib, NULL };
	char *envp[] = { NULL };
	posix_spawn_file_actions_t fa;
	posix_spawnattr_t attr;
	char msg[201];
	uint32_t n = 0;
	int sv[2], r;
	int32_t st;

	if (b->fd >= 0)
		return 0;
	if (now_ms() < b->retry_ms)
		return -1;
	b->retry_ms = now_ms() + 1000;
	if (socketpair(AF_UNIX, SOCK_STREAM | SOCK_CLOEXEC, 0, sv)) {
		LOG("socketpair: %s", strerror(errno));
		return -1;
	}
	posix_spawn_file_actions_init(&fa);
	posix_spawn_file_actions_adddup2(&fa, sv[1], 0);
	posix_spawn_file_actions_adddup2(&fa, sv[1], 1);
	posix_spawnattr_init(&attr);
#ifdef POSIX_SPAWN_CLOEXEC_DEFAULT
	posix_spawnattr_setflags(&attr, POSIX_SPAWN_CLOEXEC_DEFAULT);
#endif
	r = posix_spawn(&b->pid, helper ? helper : HELPER, &fa, &attr, argv, envp);
	posix_spawn_file_actions_destroy(&fa);
	posix_spawnattr_destroy(&attr);
	close(sv[1]);
	if (r) {
		close(sv[0]);
		b->pid = -1;
		LOG("cannot start %s: %s", helper ? helper : HELPER, strerror(r));
		return -1;
	}
	b->fd = sv[0];
	st = call(b, ZXL_HELLO, NULL, 0, msg, sizeof(msg) - 1, &n);
	if (st != 0) {
		msg[st == INT32_MIN ? 0 : n] = 0;
		stop(b, NULL);
		LOG("decoder helper did not start: %s", msg[0] ? msg : "no reply");
		/* It runs but cannot load the decoder: that will not fix itself mid-stream. */
		if (st != INT32_MIN)
			b->retry_ms = now_ms() + 30000;
		return -1;
	}
	if (b->configured && call(b, ZXL_CONFIGURE, b->cfg, sizeof(b->cfg), NULL, 0, NULL) != 0) {
		stop(b, "configuration refused");
		return -1;
	}
	return 0;
}

EXPORT void *ldac_BCO_init(decoded_data_callback_t decode_callback)
{
	struct bco *b = calloc(1, sizeof(*b));
	if (!b)
		return NULL;
	b->cb = decode_callback;
	b->fd = -1;
	b->pid = -1;
	start(b);
	return b;
}

EXPORT int32_t ldac_BCO_cleanup(void *h)
{
	struct bco *b = h;
	if (!b)
		return -1;
	stop(b, NULL);
	idle(b);
	free(b);
	return 0;
}

EXPORT int32_t ldac_BCO_configure(void *h, int32_t sample_rate, int32_t bits_per_sample,
				  int32_t channel_mode)
{
	struct bco *b = h;
	if (!b)
		return -1;
	b->cfg[0] = sample_rate;
	b->cfg[1] = bits_per_sample;
	b->cfg[2] = channel_mode;
	b->configured = 1;
	b->win_ms = 0;
	b->win_bytes = 0;
	if (start(b))
		return -1;
	if (call(b, ZXL_CONFIGURE, b->cfg, sizeof(b->cfg), NULL, 0, NULL) != 0) {
		LOG("configuration %d Hz, %d bits, mode %d refused", sample_rate, bits_per_sample,
		    channel_mode);
		return -1;
	}
	return 0;
}

EXPORT int32_t ldac_BCO_decode_packet(void *h, void *data, int32_t length)
{
	struct bco *b = h;
	uint32_t n = 0;
	int32_t st;
	if (!b || !data || length <= 0 || length > ZXL_MAX_PACKET || start(b))
		return -1;
	st = call(b, ZXL_PACKET, data, length, b->pcm, sizeof(b->pcm), &n);
	if (n && b->cb)
		b->cb(b->pcm, n);
	if (st > 0)
		count(b, length);
	return st > 0 ? 0 : -1;
}

static int32_t reset(void *h)
{
	struct bco *b = h;
	if (!b)
		return -1;
	idle(b);
	if (b->fd < 0)
		return 0;
	return call(b, ZXL_RESET, NULL, 0, NULL, 0, NULL) == 0 ? 0 : -1;
}

EXPORT int32_t ldac_BCO_start(void *h) { return reset(h); }
EXPORT int32_t ldac_BCO_suspend(void *h) { return reset(h); }
