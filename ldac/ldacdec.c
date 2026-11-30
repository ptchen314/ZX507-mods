/*
 * zx507-ldacdec: the LDAC decoder for the Android 13 Bluetooth receiver. 32-bit, because the
 * only LDAC decoder there is, Sony's libldacBTBC.so from a NW-ZX300 or NW-WM1 firmware, is
 * 32-bit (and glibc, hard-float: ldac/patch-lib.py makes it loadable here). libldacBT_bco.so in
 * the 64-bit Bluetooth process starts this and talks to it over fds 0 and 1 (proto.h).
 *
 * Sony's interface, read from the library's code (it has no header):
 *   void *ldac_get_handle(void);
 *   int ldac_init_handle_decode(void *h, int channel_config, int sample_rate, int nshift,
 *                               int, int);          channel_config 0 mono, 1 dual, 2 stereo
 *   int ldac_decode(void *h, unsigned char *frame, unsigned char *pcm, int fmt,
 *                   int frame_bytes, int *used, int *written);   fmt 2 S16, 3 S24, 4 S32
 *   int ldac_get_error_code(void *h); void ldac_close_handle(void *h);
 *   void ldac_free_handle(void *h); int ldac_get_version(void);
 * ldac_decode takes one frame (3-byte header and its data) and re-initialises the handle
 * itself when a frame's header changes the rate or channels.
 *
 * Usage: zx507-ldacdec [library]    (default /system/lib/libldacBTBC.so)
 *
 * The library sits in /system/lib itself: a /system/bin program's default linker namespace is
 * isolated, and only its search path (/system/lib, not subdirectories) and permitted paths
 * are accessible to it (devlog 2026-11-29).
 *
 * SPDX-License-Identifier: Apache-2.0
 */
#include <android/log.h>
#include <dlfcn.h>
#include <errno.h>
#include <signal.h>
#include <stdarg.h>
#include <stdio.h>
#include <string.h>
#include <sys/prctl.h>
#include <unistd.h>

#include "proto.h"

#define LIB "/system/lib/libldacBTBC.so"
#define EXPORT __attribute__((visibility("default")))

static void warn_log(const char *fmt, ...) __attribute__((format(printf, 1, 2)));
static void warn_log(const char *fmt, ...)
{
	va_list ap;
	va_start(ap, fmt);
	__android_log_vprint(ANDROID_LOG_WARN, "zx507-ldacdec", fmt, ap);
	va_end(ap);
	va_start(ap, fmt);
	fprintf(stderr, "zx507-ldacdec: ");
	vfprintf(stderr, fmt, ap);
	fputc('\n', stderr);
	va_end(ap);
}

/* What the library imports that bionic lacks or has with another float ABI. */
static float (*m_floorf)(float);
static double (*m_sin)(double);
static void (*m_sincos)(double, double *, double *);
EXPORT __attribute__((pcs("aapcs-vfp"))) float zxflrf(float x) { return m_floorf(x); }
EXPORT __attribute__((pcs("aapcs-vfp"))) double zxs(double x) { return m_sin(x); }
EXPORT __attribute__((pcs("aapcs-vfp"))) void zxsncs(double x, double *s, double *c)
{
	m_sincos(x, s, c);
}
EXPORT int __printf_chk(int flag, const char *fmt, ...)
{
	va_list ap;
	int n;
	(void)flag;
	va_start(ap, fmt);
	n = vfprintf(stderr, fmt, ap);
	va_end(ap);
	return n;
}

static void *(*ldac_get_handle)(void);
static int (*ldac_init_handle_decode)(void *, int, int, int, int, int);
static int (*ldac_decode)(void *, unsigned char *, unsigned char *, int, int, int *, int *);
static int (*ldac_get_error_code)(void *);
static void (*ldac_close_handle)(void *);
static void (*ldac_free_handle)(void *);
static int (*ldac_get_version)(void);

static char load_error[200];

static int load(const char *path)
{
	void *m = dlopen("libm.so", RTLD_NOW), *l;
	if (!m || !(m_floorf = dlsym(m, "floorf")) || !(m_sin = dlsym(m, "sin")) ||
	    !(m_sincos = dlsym(m, "sincos"))) {
		snprintf(load_error, sizeof(load_error), "libm: %s", dlerror());
		return -1;
	}
	if (!(l = dlopen(path, RTLD_NOW))) {
		snprintf(load_error, sizeof(load_error), "%s", dlerror());
		return -1;
	}
#define SYM(n) \
	if (!(*(void **)&n = dlsym(l, #n))) { \
		snprintf(load_error, sizeof(load_error), "%s: no %s", path, #n); \
		return -1; \
	}
	SYM(ldac_get_handle) SYM(ldac_init_handle_decode) SYM(ldac_decode)
	SYM(ldac_get_error_code) SYM(ldac_close_handle) SYM(ldac_free_handle) SYM(ldac_get_version)
#undef SYM
	return 0;
}

static int in_fd = 0, out_fd = -1;

static int read_full(void *buf, size_t n)
{
	unsigned char *p = buf;
	while (n) {
		ssize_t r = read(in_fd, p, n);
		if (r < 0 && errno == EINTR)
			continue;
		if (r <= 0)
			return -1;
		p += r;
		n -= r;
	}
	return 0;
}

static int write_full(const void *buf, size_t n)
{
	const unsigned char *p = buf;
	while (n) {
		ssize_t r = write(out_fd, p, n);
		if (r < 0 && errno == EINTR)
			continue;
		if (r <= 0)
			return -1;
		p += r;
		n -= r;
	}
	return 0;
}

static int reply(int32_t status, const void *data, uint32_t len)
{
	struct zxl_rep rep = { status, len };
	return write_full(&rep, sizeof(rep)) || (len && write_full(data, len)) ? -1 : 0;
}

static void *handle;
static int cfg_rate, cfg_cc = 2, cfg_fmt = 4, cfg_bytes = 4;

static int open_decoder(void)
{
	int r;
	if (handle) {
		ldac_close_handle(handle);
		ldac_free_handle(handle);
	}
	if (!(handle = ldac_get_handle())) {
		warn_log("ldac_get_handle failed");
		return -1;
	}
	r = ldac_init_handle_decode(handle, cfg_cc, cfg_rate, 0, 0, 0);
	if (r < 0) {
		warn_log("ldac_init_handle_decode(%d, %d): %d", cfg_cc, cfg_rate,
		     ldac_get_error_code(handle));
		return -1;
	}
	return 0;
}

static int configure(const int32_t *c)
{
	int rate = c[0], bits = c[1], mode = c[2];
	if (rate != 44100 && rate != 48000 && rate != 88200 && rate != 96000)
		return -1;
	switch (bits) {
	case 16: cfg_fmt = 2; cfg_bytes = 2; break;
	case 24: cfg_fmt = 3; cfg_bytes = 3; break;
	case 32: cfg_fmt = 4; cfg_bytes = 4; break;
	default: return -1;
	}
	switch (mode) {
	case 4: cfg_cc = 0; break;
	case 2: cfg_cc = 1; break;
	case 1: cfg_cc = 2; break;
	default: return -1;
	}
	cfg_rate = rate;
	return open_decoder();
}

static unsigned char pcm[ZXL_MAX_PCM];

static int decode_packet(unsigned char *p, int len, uint32_t *out_len)
{
	int frames = p[0] & 0x0f, done = 0, pos = 1, n = 0;
	*out_len = 0;
	if (!handle)
		return -1;
	while (done < frames && pos + 3 <= len) {
		int used = 0, written = 0;
		/* Room for one more frame at the largest size the sink can be configured for. */
		if (n + 256 * 2 * cfg_bytes > (int)sizeof(pcm))
			break;
		if (p[pos] != 0xaa) {
			warn_log("frame %d: no sync word", done);
			break;
		}
		if (ldac_decode(handle, p + pos, pcm + n, cfg_fmt, len - pos, &used, &written) < 0 ||
		    used <= 0) {
			warn_log("frame %d: error %d", done, ldac_get_error_code(handle));
			break;
		}
		pos += used;
		n += written;
		done++;
	}
	*out_len = n;
	return done ? done : -1;
}

int main(int argc, char **argv)
{
	static unsigned char buf[ZXL_MAX_PACKET];
	struct zxl_req req;
	int loaded;

	prctl(PR_SET_PDEATHSIG, SIGKILL);
	signal(SIGPIPE, SIG_IGN);
	/* The library prints with puts(): keep it off the protocol. */
	out_fd = dup(1);
	dup2(2, 1);
	loaded = load(argc > 1 ? argv[1] : LIB) == 0;
	if (!loaded)
		warn_log("%s", load_error);

	while (read_full(&req, sizeof(req)) == 0) {
		uint32_t n = 0;
		int r;
		if (req.len > sizeof(buf) || (req.len && read_full(buf, req.len))) {
			warn_log("bad request (op %u, %u bytes)", req.op, req.len);
			return 1;
		}
		if (req.op == ZXL_HELLO) {
			int32_t v;
			if (!loaded) {
				r = reply(-1, load_error, strlen(load_error));
			} else {
				v = ldac_get_version();
				r = reply(0, &v, sizeof(v));
			}
		} else if (!loaded) {
			r = reply(-1, NULL, 0);
		} else if (req.op == ZXL_CONFIGURE && req.len == 12) {
			int32_t c[3];
			memcpy(c, buf, sizeof(c));
			r = reply(configure(c), NULL, 0);
		} else if (req.op == ZXL_PACKET && req.len > 0) {
			int frames = decode_packet(buf, req.len, &n);
			r = reply(frames, pcm, n);
		} else if (req.op == ZXL_RESET) {
			r = reply(cfg_rate ? open_decoder() : 0, NULL, 0);
		} else {
			r = reply(-1, NULL, 0);
		}
		if (r)
			return 1;
	}
	return 0;
}
