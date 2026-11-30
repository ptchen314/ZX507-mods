/*
 * Drives libldacBT_bco.so the way Android 13's a2dp_vendor_ldac_decoder.cc does: dlopen,
 * the six ldac_BCO_* symbols, init with a callback, configure (32-bit, as the stack does for
 * LDAC), start, one decode_packet per packet, suspend, cleanup. The callback writes the PCM.
 *
 * Usage: bco-test <libldacBT_bco.so> <rate> <in.pkts> <out.s32>
 *   (ZX507_LDACDEC and ZX507_LDACDEC_LIB point the library at the helper and decoder)
 *
 * SPDX-License-Identifier: Apache-2.0
 */
#include <dlfcn.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <time.h>

typedef void (*decoded_data_callback_t)(uint8_t *buf, uint32_t len);
static FILE *out;
static unsigned long total;

static void on_pcm(uint8_t *buf, uint32_t len)
{
	fwrite(buf, 1, len, out);
	total += len;
}

int main(int argc, char **argv)
{
	void *(*init)(decoded_data_callback_t);
	int32_t (*cleanup)(void *), (*start)(void *), (*suspend)(void *);
	int32_t (*decode)(void *, void *, int32_t), (*configure)(void *, int32_t, int32_t, int32_t);
	unsigned char pkt[4096];
	unsigned short n;
	int packets = 0, failed = 0;
	struct timespec t0, t1;
	double secs, audio;
	void *l, *h;
	FILE *in;

	if (argc != 5) {
		fprintf(stderr, "usage: bco-test <lib> <rate> <in.pkts> <out.s32>\n");
		return 2;
	}
	if (!(l = dlopen(argv[1], RTLD_NOW))) {
		fprintf(stderr, "%s\n", dlerror());
		return 1;
	}
	*(void **)&init = dlsym(l, "ldac_BCO_init");
	*(void **)&cleanup = dlsym(l, "ldac_BCO_cleanup");
	*(void **)&decode = dlsym(l, "ldac_BCO_decode_packet");
	*(void **)&start = dlsym(l, "ldac_BCO_start");
	*(void **)&suspend = dlsym(l, "ldac_BCO_suspend");
	*(void **)&configure = dlsym(l, "ldac_BCO_configure");
	if (!init || !cleanup || !decode || !start || !suspend || !configure) {
		fprintf(stderr, "missing ldac_BCO_* symbol\n");
		return 1;
	}
	if (!(in = fopen(argv[3], "rb")) || !(out = fopen(argv[4], "wb"))) {
		perror("open");
		return 1;
	}
	if (!(h = init(on_pcm)) || configure(h, atoi(argv[2]), 32, 1) || start(h)) {
		fprintf(stderr, "init/configure/start failed\n");
		return 1;
	}
	clock_gettime(CLOCK_MONOTONIC, &t0);
	while (fread(&n, 2, 1, in) == 1 && n <= sizeof(pkt) && fread(pkt, 1, n, in) == n) {
		packets++;
		failed += decode(h, pkt, n) != 0;
	}
	clock_gettime(CLOCK_MONOTONIC, &t1);
	suspend(h);
	cleanup(h);
	fclose(out);
	secs = (t1.tv_sec - t0.tv_sec) + (t1.tv_nsec - t0.tv_nsec) / 1e9;
	audio = total / (atof(argv[2]) * 2 * 4);
	printf("%d packets, %d failed, %lu PCM bytes: %.2f s of audio in %.2f s (%.1f%% of real time)\n",
	       packets, failed, total, audio, secs, audio > 0 ? 100 * secs / audio : 0);
	return failed != 0;
}
