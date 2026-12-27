#pragma once

#include <stdint.h>
#define AUDIO_STATS 10

struct aaudio;

int aaudio_stats(struct aaudio *ctx,int64_t *out);
void aaudio_init(struct aaudio **ctx_out);
void aaudio_destroy(struct aaudio **ctx_out);
void aaudio_set_delay(struct aaudio *ctx, int millis);
void aaudio_tick(struct aaudio *ctx);
void aaudio_play(int16_t *pcm, uint32_t frames, void *opaque);
