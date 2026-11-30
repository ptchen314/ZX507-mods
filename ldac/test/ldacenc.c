/*
 * Test input for the LDAC receiver: encodes interleaved stereo S32 PCM with AOSP's LDAC encoder
 * (external/libldac, the one the Android source side uses) into A2DP LDAC packets, the way
 * a2dp_vendor_ldac_encoder.cc frames them: a frame-count byte, then the frames.
 *
 * Output: for each packet, its length (u16 LE) and the packet.
 * Usage: ldacenc <rate> <eqmid: 0 HQ, 1 SQ, 2 MQ> <in.s32> <out.pkts>
 *
 * SPDX-License-Identifier: Apache-2.0
 */
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include "ldacBT.h"

int main(int argc, char **argv)
{
	HANDLE_LDAC_BT h;
	FILE *in, *out;
	int rate, eqmid, packets = 0, frames_total = 0;
	unsigned char stream[1024], pkt[1100];
	int32_t pcm[LDACBT_ENC_LSU * 2];
	size_t got;

	if (argc != 5) {
		fprintf(stderr, "usage: ldacenc <rate> <eqmid> <in.s32> <out.pkts>\n");
		return 2;
	}
	rate = atoi(argv[1]);
	eqmid = atoi(argv[2]);
	if (!(in = fopen(argv[3], "rb")) || !(out = fopen(argv[4], "wb"))) {
		perror("open");
		return 1;
	}
	h = ldacBT_get_handle();
	if (ldacBT_init_handle_encode(h, 679, eqmid, LDACBT_CHANNEL_MODE_STEREO,
				      LDACBT_SMPL_FMT_S32, rate)) { /* 679: the minimum LDAC MTU */
		fprintf(stderr, "init: %d\n", ldacBT_get_error_code(h));
		return 1;
	}
	for (;;) {
		int used = 0, sz = 0, frames = 0;
		void *p = NULL;
		got = fread(pcm, sizeof(int32_t) * 2, LDACBT_ENC_LSU, in);
		if (got) {
			memset(pcm + got * 2, 0, (LDACBT_ENC_LSU - got) * 2 * sizeof(int32_t));
			p = pcm;
		}
		if (ldacBT_encode(h, p, &used, stream, &sz, &frames)) {
			fprintf(stderr, "encode: %d\n", ldacBT_get_error_code(h));
			return 1;
		}
		if (sz > 0) {
			unsigned short n = sz + 1;
			pkt[0] = frames & 0x0f;
			memcpy(pkt + 1, stream, sz);
			fwrite(&n, 2, 1, out);
			fwrite(pkt, 1, n, out);
			packets++;
			frames_total += frames;
		}
		if (!got && sz <= 0)
			break;
	}
	fprintf(stderr, "ldacenc: %d packets, %d frames, %d kbps\n", packets, frames_total,
		ldacBT_get_bitrate(h));
	ldacBT_free_handle(h);
	fclose(out);
	return 0;
}
