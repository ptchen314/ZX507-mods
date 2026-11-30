/*
 * The protocol between libldacBT_bco.so (64-bit, in the Bluetooth process) and zx507-ldacdec
 * (32-bit, runs Sony's decoder): a socketpair on the helper's fds 0 and 1, one request and one
 * reply at a time, both a little-endian header followed by len bytes.
 *
 * HELLO      -> status 0 and the decoder's version (int32), or -1 and why it did not load
 * CONFIGURE  {int32 sample_rate, bits_per_sample, channel_mode (A2DP LDAC: 4 mono, 2 dual,
 *            1 stereo)} -> status 0 or -1
 * PACKET     an A2DP LDAC media payload (frame count byte, then the frames)
 *            -> status = frames decoded, or -1 if none were; the PCM (interleaved, in the
 *            configured bits per sample) of every frame that decoded
 * RESET      a new decoder handle with the same configuration -> status 0 or -1
 *
 * SPDX-License-Identifier: Apache-2.0
 */
#ifndef ZX507_LDAC_PROTO_H
#define ZX507_LDAC_PROTO_H

#include <stdint.h>

enum { ZXL_HELLO = 1, ZXL_CONFIGURE = 2, ZXL_PACKET = 3, ZXL_RESET = 4 };

struct zxl_req {
	uint32_t op;
	uint32_t len;
};

struct zxl_rep {
	int32_t status;
	uint32_t len;
};

/* An A2DP packet fits one L2CAP MTU (at most 1021 bytes on EDR 3 Mbps links, a little more
 * on some stacks). */
#define ZXL_MAX_PACKET 4096
/* At most 15 frames per packet (4-bit count), 256 samples a frame at 88.2/96 kHz, 2 channels,
 * 4 bytes a sample. */
#define ZXL_MAX_FRAMES 15
#define ZXL_MAX_PCM (ZXL_MAX_FRAMES * 256 * 2 * 4)

#endif
