#pragma once

#include <stdint.h>
#include <stdlib.h>
#include <string.h>

// Only the writer touches this scratch space. Samples here have ALREADY
// been written to Android. They never delay the next packet.
#define HISTORY 1152
#define OVERLAP 96

struct continuity {
    int16_t tail[2*HISTORY];
    int valid;
    int period;
    int covered;
};

static void remember(struct continuity *h, const int16_t *pcm, int n)
{
    if (n > HISTORY) {
        pcm += 2*(n-HISTORY);
        n = HISTORY;
    }
    memmove(h->tail,h->tail+2*n,2*(HISTORY-n)*sizeof(int16_t));
    memcpy(h->tail+2*(HISTORY-n),pcm,2*n*sizeof(int16_t));
    h->valid += n;
    if (h->valid > HISTORY) h->valid = HISTORY;
    h->covered = h->period = 0;
}

// Match both channels together. Reject a poor match (noise, percussion)
// instead of looping a transient. Only search on a discontinuity.
static int matching_period(const struct continuity *h)
{
    const int16_t *end = h->tail + 2*(HISTORY-OVERLAP);
    int64_t energy=0;
    for (int i=0;i<2*OVERLAP;i+=4)
        energy += (int64_t)end[i]*end[i] + (int64_t)end[i+1]*end[i+1];
    if (energy < 96*16*16) return 0;
    int64_t best = energy/3;
    int period=0;
    for (int lag=144; lag<=960 && lag+OVERLAP<=h->valid; ++lag) {
        int64_t err=0;
        const int16_t *older=end-2*lag;
        for (int i=0;i<2*OVERLAP;i+=4) {
            int dl=end[i]-older[i], dr=end[i+1]-older[i+1];
            err += (int64_t)dl*dl + (int64_t)dr*dr;
            if (err>=best) break;
        }
        if (err<best) {
            period=lag;
            best=err;
            if (best==0) break;
        }
    }
    return period;
}

// Use a single short continuation. After 5 ms attenuate it smoothly to
// zero by 20 ms, even if the source stays silent. No replay on long gaps.
static int continuation(const struct continuity *h, int pos, int channel)
{
    if (pos >= 960 || !h->valid) return 0;
    int last=h->tail[2*(HISTORY-1)+channel];
    if (!h->period)
        return pos>=OVERLAP ? 0 : last*(OVERLAP-pos-1)/OVERLAP;
    int index=HISTORY-h->period + pos%h->period;
    int sample=h->tail[2*index+channel];
    if (pos<12) sample=(last*(11-pos)+sample*(pos+1))/12;
    if (pos>=240) sample=sample*(959-pos)/720;
    return sample;
}

static void bridge_gap(struct continuity *h, int16_t *pcm, int n)
{
    if (!h->covered) h->period=matching_period(h);
    for (int i=0;i<n;i++)
        for (int c=0;c<2;c++)
            pcm[2*i+c]=(int16_t)continuation(h,h->covered+i,c);
}

static void rejoin(struct continuity *h, int16_t *pcm, int n)
{
    if (!h->covered) h->period=matching_period(h);
    if (n>OVERLAP) n=OVERLAP;
    for (int i=0;i<n;i++) {
        for (int c=0;c<2;c++) {
            int old=continuation(h,h->covered+i,c);
            pcm[2*i+c]=(int16_t)((old*(n-i-1)+pcm[2*i+c]*(i+1))/n);
        }
    }
}
