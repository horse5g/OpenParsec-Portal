# Portal streaming pipeline · 0.2.1-portal.24

## Decision

Keep standard GL as the default, Low Latency Video and Low Latency Wi-Fi on, software decoding off, and session audio delay at zero. Existing preferences are respected. For an A/B comparison, select **Experimental Renderer**, start a new session and compare **EGL Presentation Timing** off and on. Turning the renderer off returns to standard GL. Use **Show Performance Stats** for the compact display and **Detailed Performance Stats** for graphs and percentiles.

See the [.24 correction](#portal-24-correction) for the installed version and the [.22 burst tests](#portal-22-burst-tests) for its scheduling policy. [Live .17 verification](#live-17-verification) identified a variable host send rate and additional losses between EGL swap and display during bursts.

The signed .16 ARM64 build was installed over .15 after all 31 physical tests passed. The release opened to the host list on a cold start in 523 ms. Android reported version code 36 and the installed APK matched SHA-256 `5bd35ef9247fa1dcfac7e0bf219f184cb3c733d611ccbf5967881a0dbc26b48c`. Testing used the archived .16 packages, independent of subsequent edits to the checkout. The release retains `com.psportal.openparsec` and the certificate verified against the original .14 APK and release workflow. No host configuration, bitrate, firmware, wireless ADB settings, signing automation or Portal Tools changes were required.

## Device baseline

The baseline was the uncommitted .14 checkout, including its existing audio-delay and pacing changes. The shared checkout also received independent controller, keyboard/mouse, touch and connection work during development. The combined build includes that work. Only the pacing policy is isolated in the comparison below.

The live .14 EGL session had Low Latency Video and Wi-Fi enabled. Across 126 valid SurfaceFlinger rows, automatic request to actual presentation measured **40.48 / 87.83 / 106.89 ms** at p50 / p95 / p99. The nearby twelve five-second SDK samples ranged from 6.8 to 9.6 fresh FPS, 3.9–4.4 ms network, 5.6–6.5 ms encode and 0.3–0.6 ms decode. The actual refresh period was 16.667 ms. Content cadence and source timestamps were unknown. These are local observations during low fresh-frame delivery.

A single snapshot showed 261,793 KiB PSS, 400,216 KiB RSS, 68% process CPU as reported by Android, thermal status 0 and battery temperature 35.7 °C. This cannot establish sustained resource use or battery drain. No matched live streaming measurements exist for the updated renderer, GPU utilization, audio quality, button-to-screen latency, thermals or memory growth. See the live .16 measurements below for the separate motion and low-cadence results. The earlier roughly 21 ms synthetic result used a different workload.

## Controlled replay results

The same `PacingReplay` driver ran against both versions of `VideoPacer`. Each row represents one simulated hour and 120 stalls. Timings are milliseconds from release of withheld frames until the simulated queue emptied, rounded down to whole milliseconds. The source continues producing frames during recovery. Calls cost 1.5 ms each in this model. These are deterministic scheduling results. They exclude GPU, Android scheduling, SDK internals, network transport and panel latency.

| Source / display, stimulus | .14 p50 / p95 / p99 | .16 p50 / p95 / p99 |
| --- | ---: | ---: |
| 60 / 60 Hz, 100 ms | 33 / 50 / 50 | 33 / 33 / 33 |
| 60 / 60 Hz, 250 ms | 116 / 116 / 116 | 83 / 83 / 83 |
| 60 / 60 Hz, 500 ms | 233 / 233 / 233 | 166 / 166 / 166 |
| 23.976 / 59.94 Hz, 500 ms + jitter | 67 / 67 / 167 | 50 / 50 / 83 |
| 24 / 59.94 Hz, 500 ms + jitter | 67 / 67 / 167 | 50 / 50 / 83 |
| 25 / 59.94 Hz, 500 ms + jitter | 67 / 67 / 167 | 50 / 50 / 83 |
| 29.97 / 59.94 Hz, 500 ms + jitter | 83 / 100 / 200 | 67 / 67 / 100 |
| 30 / 59.94 Hz, 500 ms + jitter | 83 / 100 / 200 | 67 / 67 / 100 |
| 50 / 59.94 Hz, 500 ms + jitter | 184 / 234 / 300 | 133 / 150 / 167 |
| 59.94 or 60 / 59.94 Hz, 500 ms + jitter | 234 / 367 / 367 | 167 / 200 / 217 |
| Variable / 60 Hz, 500 ms + jitter | 83 / 233 / 300 | 66 / 166 / 166 |

At stable 60/60 both policies delivered 216,000 fresh frames, skipping zero. Refreshes with an extra SDK draw fell from 26,999 to 18,001 (33.3% fewer). Stable playback at each tested source rate on 60 Hz skipped zero with the updated policy. In the jittery 23.976 case the faster policy superseded 1,202 frames versus 1,094, an extra 108 per simulated hour. The variable-rate case superseded 2,905 versus 3,006. A more aggressive three-empty-refresh trigger was discarded after unnecessary skips. The final policy waits five refreshes and backs off for repeated sparse updates.

## Implementation and interpretation

- **Rendering.** The EGL thread uses the preferred [Android frame timeline](https://developer.android.com/reference/android/view/Choreographer.FrameTimeline) on API 33+, with an adaptive allowance for render cost, deadline overruns and catch-up. On an invalid prediction it uses the earlier offset policy. The .17 native swap helper pairs frame IDs with [EGL timestamp reads](https://registry.khronos.org/EGL/extensions/ANDROID/EGL_ANDROID_get_frame_timestamps.txt). Android automatically timestamps every buffer. The expected presentation time stays in the local records for deadline feedback. A bounded ring samples older swaps without fence waits. Unsupported or repeatedly invalid timestamps fall back to EGL14. Setup failure selects standard GL. Unsafe loss of an in-use SDK context still requires reconnecting. No glFinish, new framebuffer copy or additional frame queue was introduced.
- **Frame pacing.** Both paths use monotonic time and measured refresh period, with no forced integer content cadence. Sparse content reduces speculative reads. On return from a stall, overlay or pause, the client checks for fresh frames. Sustained fresh probes allow a fourth SDK call, subject to estimated next-call cost, a 7 ms maximum budget and available EGL deadline margin. A deferred probe requests earlier scheduling. A single slow SDK call cannot be preempted. EGL swaps once per fresh batch or required redraw. GLSurfaceView still owns its swaps. Flat latency averages no longer trigger a reconnect. The combined watchdog counts successful and repeated draws as progress.
- **Audio.** The mixer samples [AAudio](https://developer.android.com/ndk/reference/group/audio) written and consumed counters, timestamped head position when available, ring occupancy and recovery totals. Output drift estimates require three valid ten-second windows and reset on route changes, underruns or invalid clock history. After an underrun the shortfall check temporarily moves from 4 to 6 ms before the estimated mixer tick. Timed waits skip redundant checks until the next known deadline. Pending PCM still wakes the writer immediately. Existing 48 kHz playback, 2,880-frame ring, bounded gap continuation, crossfade, volume, routing, manual delay and three-timeout reopen remain. The writer blends after a failed write and reclaims only concealed debt above three mixer periods. No resampling or automatic source skew correction was enabled. A local device clock rate alone cannot establish source drift.
- **Input.** Separate input and render locks share a teardown barrier. Touch requests unbuffered delivery and UI cursor updates avoid an extra post. A session event reader polls at 10 ms intervals with a 32-event cap. Rumble updates use one atomic motor pair and a coalesced UI callback. DualSense keeps the existing TCP_NODELAY, independent feedback reader, neutral holding reports, shortcuts and helper protocol. Trigger reports reuse a buffer. Active HID idle checks are bounded at 25 ms. Normal ready data wakes poll immediately. Additional event-thread cost needs a device measurement.
- **Diagnostics.** The compact HUD samples one SDK status snapshot twice per second. Detailed mode adds bounded 240-sample histories and two 60-point traces. Fresh intervals measure new batches at the renderer. Draw includes SDK calls and catch-up. Swap to present starts at native swap entry. A late display means more than half a refresh after the predicted target. Submit misses count late CPU submissions separately. GPU completion and latch values are offsets from swap, not GPU busy time. Skipped counts superseded fresh frames. Head is the last timestamped device position in frames. Mixer and ring exclude manual delay and downstream acoustic latency. The graphs show successive fresh intervals and sampled RTT, with separate time axes and a 50 ms height limit. Unavailable series are hidden or marked with a dash. Raw SDK log forwarding is disabled in all builds.
- **Limits.** The bundled SDK's GL call reports fresh or repeated video. Client status supplies averaged latencies and a software fallback flag. Hardware use is an inference. Actual codec, stream dimensions, source PTS, encoded packets and queue depth are unavailable on this path. PollFrame returns a system-memory image and would compete with SDK rendering. There is no public client texture handoff here. The SDK GL path stays in place. A full native loop and native Choreographer replacement were deferred pending an equivalent device benchmark. No local clock subtraction is presented as source lip-sync. Network, draw, presentation and audio pressure can be inspected separately. Source-side faults cannot be identified conclusively.

## Verification

The .14 baseline passed 22 JVM tests. For the combined build, Gradle ran 42 tests in each of debug and release, with zero failures or skips. Release lint, APK assembly, zip alignment and certificate verification passed. The existing Android Gradle plugin warns about compile SDK 35. The portable C17 test in `app/src/test/cpp/playback_test.c` passed 17 one-hour output-clock replays from −200 to +200 ppm, route reset, late-burst bounds and waveform continuity. The tests exercise local logic and cannot validate audible results.

To reproduce the scheduling comparison, compile `PacingReplay.java` in the test source tree with each version of `VideoPacer.java` and run `com.example.parsecdemo.PacingReplay`. Jitter periodically withholds one or two display ticks. The variable stream changes rate every ten seconds. A separate JVM test checks a 12 ms synthetic deadline with the adaptive scheduler.

## Physical .16 Portal verification · 26 December 2026

All 31 instrumentation tests passed on the Portal in the separate `com.psportal.openparsec.testbuild` package. The first group covered menus, hide and restore, controller mapping, touch, the approval lifecycle and session storage (20 tests). The second covered playback, audio and timing (11 tests), including EGL setup failure, controlled context recreation, repeated client replacement, pause and resume, input and audio progress during a 180 ms draw stall, and preference persistence.

### Synthetic renderer comparison

`DisplayTimingTest#compareRenderers` ran the same full-rate synthetic workload on all three paths for about 3.15 seconds per mode. The test suppressed explicit presentation hints so SurfaceFlinger automatic request timestamps remained comparable. Each row includes 126 valid display queue measurements. A gap is a spacing between successive presentations greater than 24.5 ms.

| Mode | Median ms | p95 ms | p99 ms | Gaps | Process CPU ms / elapsed ms | PSS KiB |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| Standard GL | 20.79 | 22.79 | 23.31 | 0 | 2,244 / 3,154 | 93,695 |
| Previous EGL timing | 21.21 | 22.77 | 23.81 | 0 | 1,601 / 3,162 | 99,226 |
| EGL Presentation Timing | 19.50 | 21.08 | 21.49 | 6 | 1,656 / 3,167 | 99,954 |

The new timing reduced the synthetic median by 1.72 ms compared with previous EGL timing, with more long presentation intervals. Its native swap-entry to actual presentation measurements were 21.0 / 27.8 / 29.3 ms. Two of 184 submissions were past deadline and two of 181 measured presentations were late. These counters have different starting points from the SurfaceFlinger queue figures. The synthetic 30-frame backlog drained in 169 ms on standard GL and 282 ms on the new EGL path. Keep the new timing experimental. The short CPU and memory snapshots include the test process, setup and run order effects.

### Audio and installation

The silent wired headset tests passed all five gain levels, packet gap and delayed burst checks, and recovery from injected write timeouts and route changes. The gap probe reported zero underruns after warm-up, 4,704 frames of concealment and 480 retired frames. The forced stall and route test logged an initial 10,080 overflow frames, then zero in the next interval. Playback advanced 471,360 frames on the final route, with zero measured drift-test underruns. Thermal status was 0 at the end of each test group.

After the in-place installation, the signed app launched successfully with the existing login. No host connection was started during installation. Audible quality, game-specific DualSense feedback, long-session battery and thermal behavior remain unverified. A matched live comparison should use the same scene, settings and HUD visibility, and correlated swap-entry timestamps for hinted frames.

## Live .16 EGL stream · 26 December 2026

The foreground release app had a live PortalEGL thread and a 60 Hz SurfaceView. Repeated explicit presentation targets were consistent with the new timing path. The session remained in the foreground during sampling. Only timing, process and mixer counters were collected.

### Local buffer post to display

| Live window | SurfaceFlinger samples | Median | p95 | p99 | Highest bin |
| --- | ---: | ---: | ---: | ---: | ---: |
| Earlier low-cadence session, about 13 FPS | 802 | 27 ms | 74 ms | 90 ms | 106 ms |
| Motion test, roughly 71 seconds | 1,999 | 19 ms | 26 ms | 32 ms | 50 ms |

These are approximate percentile bins from Android's [SurfaceFlinger TimeStats](https://android.googlesource.com/platform/frameworks/native/+/refs/heads/main/services/surfaceflinger/TimeStats/TimeStats.cpp) `post2present` histogram for the video layer. The motion sample uses counter differences to exclude earlier observations. The requested presentation time repeated across buffers, so using it as a submission time would grossly overstate queue latency. The .14 sample used automatic request timestamps and different content. These runs cannot establish a before-and-after speedup.

### Frame delivery and audio

Across an overlapping 62.09-second interval, 1,795 unique presentations averaged **28.91 FPS**. Actual presentation spacings were 33.34 ms median, 50.16 ms p95 and 66.74 ms p99. Of these intervals, 504 lasted one refresh, 760 lasted two, and 531 lasted three or more. The motion histogram showed zero compositor drops and zero late acquisitions for this layer. That does not count frames skipped or withheld upstream. Host output cadence, SDK frame availability and render-thread timing were not measured separately. There is insufficient evidence to assign the cadence limit to a specific stage.

Audio underruns stayed at three cumulative across the motion sample, with no new mixer restart or overflow logged. Short gaps still required concealment. Thermal status was 0 at the end. This is a short observation and does not measure source lip-sync or audible quality.

The motion window met the local queue targets at the observed rate. The earlier low-cadence window missed both targets. Keep the new scheduling path experimental until a matched comparison with a verified 60 FPS input establishes consistent delivery. No renderer setting or host configuration changed during this measurement.

## Live .17 verification

**26 December 2026 · Physical PlayStation Portal · 60 Hz · Qualcomm HEVC · PortalEGL with native timing active**

The main limit was the number of frames Parsec sent from the host. A second limitation appeared after EGL submission, especially in bursts. The SDK delivered close to the decoder input rate in the matched trace. The measurements cannot identify whether a game, capture cadence or Parsec policy accounted for each low-rate host interval.

### Timestamp correction

In .16 only some swaps supplied an explicit target. [Android Surface](https://android.googlesource.com/platform/frameworks/native/+/refs/heads/main/libs/gui/Surface.cpp) retains the last explicit timestamp across queues. The .16 motion run had only 73 distinct requested timestamps for 1,795 presentations. The benchmark had bypassed that code. In .17 there are no explicit timestamp writes or benchmark overrides. Predictions stay local, and the render thread requests its next vsync before calling the SDK. The callbacks share a looper and cannot execute concurrently.

The production path passed the new strictly increasing request-time assertion for 126 displayed buffers. The synthetic native timing run measured 22.28 / 24.71 / 28.59 ms at p50 / p95 / p99 with two gaps over 24.5 ms. On the signed live build, two independent SurfaceFlinger samples had **1,669 of 1,669** and **908 of 908** distinct increasing requests, each preceding the corresponding presentation. Consecutive snapshots overlapped by at least 44 and 65 records respectively. These are local queue timestamps. The fix restores measurement accuracy and does not establish a speedup.

### Where the frames went

The clearest comparison covers 20:05:19.973–20:05:32.013 on the Portal. The host estimate weights each [Parsec FPS reading](https://support.parsec.app/hc/en-us/articles/32381603663636-Stream-Overlay-Stats-and-Logging) by the time since the previous log entry, clipped to the observation window. Host logs have whole-second timestamps and the clocks were not hardware synchronized. Counts near interval boundaries can differ by a frame or more.

| Stage over 12.04 seconds | Count | Per second |
| --- | ---: | ---: |
| Host sends, approximate | — | 32.6 |
| Hardware decoder inputs | 392 | 32.56 |
| Hardware decoder completions | 391 | 32.48 |
| Render ticks | 723 | 60.05 |
| SDK calls including extra probes | 747 | 62.04 |
| Fresh SDK results | 387 | 32.14 |
| Successful EGL swaps | 387 | 32.14 |
| SurfaceView frame-available events | 363 | 30.15 |
| Distinct presentations for buffers queued in the window | 363 | 30.15 |

The .16 baseline also had 310 inputs and 310 completions in ten seconds, with 296 swaps. On .17 the 12-second window had no SDK errors, superseded fresh results or SDK draw batches taking an entire refresh. Of 387 swaps, 24 had no corresponding increase in the frame-available count. This is consistent with pending buffers being replaced in the asynchronous window queue. [Android BLASTBufferQueue](https://android.googlesource.com/platform/frameworks/native/+/refs/heads/main/libs/gui/BLASTBufferQueue.cpp) handles replacements separately. The trace does not directly count replacements. A separate 30-second SurfaceFlinger TimeStats run reported zero compositor drops, late acquisitions or bad desired presentation times. Compositor counters alone cannot account for buffers lost before acquisition.

| Portal window | Host send FPS | Fresh SDK | EGL swaps | Presented | Local queue p50 / p95 / p99 |
| --- | --- | ---: | ---: | ---: | --- |
| 20:04:37.881–20:04:43.895, burst | 51.2, 59.0, 58.7 in nearby samples | 288 | 287 | 232 | 30.26 / 45.44 / 46.16 ms |
| 20:05:17.965–20:05:50.057, mixed | ~28.9 weighted | 907 | 907 | 869 | 39.51 / 56.60 / 57.80 ms |
| 20:05:38.030–20:05:48.051, steady | ~24.1 weighted | 240 | 240 | 240 | 39.26 / 56.36 / 57.23 ms |

These windows overlap. The steady interval delivered every fresh frame at 23.95 FPS while polling at 59.97 Hz. The burst shows a meaningful local shortfall even when host output approaches 60. Over the broader 66.206-second interval starting at 20:03:59.738, 3,955 render ticks yielded 1,747 fresh results, 18 superseded frames, 1,729 swaps and 1,588 presentations. The median and p95 were 29.93 and 45.92 ms. Both live windows missed the 25 and 35 ms targets. During the mixed window the mixer underrun counter held at three after earlier audio gaps. Thermal status was zero.

Host capture and encode averaged 6.0–6.6 ms across the 20:05 readings. Network counters held at 0 slow retransmits, 5 cumulative fast retransmits and 0 congestion events throughout that minute. The host reported two isolated maxima of 94.0 and 93.1 ms at 20:04:11 and 20:06:38. There is no evidence of sustained encoder saturation or sustained congestion. A controlled future test should hold host output near 60 FPS and compare window swap intervals while checking both displayed frames and queue latency.

### Verification and reproducibility

44 unit tests passed per build variant and 37 isolated physical tests passed. The release installed over .16 with the existing certificate and package ID. Android reported .17 and the installed APK matched SHA-256 `62d57deaf57c4d51a63e5071b293ec5e53ed1c36fd086ae0086410f3a55baa8d`. The existing login and EGL preference worked after the update. No host settings changed.

For a repeat run, temporarily enable debug logging for the `PortalTiming` tag and take differences of the cumulative video counters using their monotonic millisecond field. The counters distinguish render ticks, all SDK calls, successful fresh results, negative statuses, superseded results, draw batches lasting at least a refresh, cumulative draw time and completed EGL swaps. Restore the previous log level afterward. This run restored the initially empty tag. Collect only numeric video and graphics trace events for the app process. Compare Codec2 queue and completion counts with swaps and the video SurfaceView callback count. The trace clock was aligned to the SurfaceFlinger monotonic clock using the modal difference between frame-available events and request timestamps (1,854.0422 seconds for this boot). Shifting alignment by ±4 ms did not change any event count in the 12.04-second sample. Deduplicate overlapping SurfaceFlinger snapshots and group displayed buffers by request time for comparison with submissions. No stream content or session identifiers are needed.

## Portal .18 queue tests

**Physical Portal, 26 December 2026.** With Low Latency Video and EGL Presentation Timing enabled, the experimental Portal renderer now requests swap interval one. This prevents the asynchronous producer from freely overwriting a waiting buffer. The standard renderer and untimed Portal EGL path keep the previous behavior. Android continues to timestamp each buffer automatically. The display thread starts a draw about 2.5–4 ms into a 60 Hz refresh and can move earlier for a tight deadline or backlog. When the SDK redraws an old frame, a nonblocking GL flush submits that work without presenting a duplicate. No new buffer, CPU fence wait, or resolution change was added.

The tuning runs exposed a tradeoff. Some later offsets retained every buffer but spent over 20 ms in the swap path before the window saw the buffer. Bursts could take 1.8 seconds despite a 20 ms queue median. The regression test checks **both delivery and elapsed time**. A single queue percentile can hide time spent before submission.

### Controlled motion

`DisplayTimingTest#variableRateQueue` uses the actual EGL view and a full-screen 1920 × 1080 texture with a moving stripe. A zero-timeout miss redraws the previous image. Each pass starts at 24 FPS for 90 ticks, then requests 61 consecutive frames across 60 refresh intervals. The test checks advancing requests, delivered counts and burst duration. It uses a synthetic workload and does not include live HEVC decoding.

| Run | Overall queue median | Queue p95 | Burst frames | Burst span | Intervals over 24.5 ms in bursts |
| --- | ---: | ---: | ---: | ---: | ---: |
| Isolated, 3 passes | 20.52–20.65 ms | 23.91–24.65 ms | 183/183 | 1,000.84–1,001.00 ms | 0 |
| Combined suite, 3 passes | 22.13–22.41 ms | 23.55–23.72 ms | 183/183 | 998.98–1,000.61 ms | 0 |
| Isolated rerun, 3 passes | 21.40–21.62 ms | 23.63–33.82 ms | 183/183 | 998.79–1,000.73 ms | 0 |

All nine passes also presented all 324 sparse frames. Native swap-entry-to-display medians ranged from 22.0 to 23.1 ms. The separate continuous synthetic test measured 23.89 / 24.99 / 25.35 ms at p50 / p95 / p99 with no presentation gaps above 24.5 ms.

### Live .18

The signed ARM64 release was installed over .17 and its SHA-256 matched `6d7a3c69833392d2eb8cf35566f0818710d89e945270562031c8b646d543967d`. All 38 physical tests passed across runs. The first combined run had one audio gap failure when the .17 stream resumed and the mixer reported 1,924 frames per burst. The isolated audio rerun measured 960 frames per burst with no gap-test or drift-test underruns. No audio code changed.

| Live window | Fresh | Superseded | Swaps | Distinct presentations | p50 / p95 / p99, ms |
| --- | ---: | ---: | ---: | ---: | ---: |
| 62.260 s, mixed | 2,541 | 6 | 2,535 | 2,535 | 34.41 / 43.94 / 59.85 |
| Fastest 6.033 s of that sample | 320 | 0 | 320 | 320 | 26.60 / 43.15 / 57.36 |
| Separate 30.078 s of motion | 1,283 | 7 | 1,276 | 1,276 | 37.32 / 43.72 / 50.01 |

All measured swaps reached the display. The first sample had 59.89 draw ticks per second and no SDK errors. The live CPU draw phase stayed close to the 2.5 ms lower limit. A late display on its own repeatedly pushed rendering earlier even when the SDK was responding quickly. Audio logs recorded four cumulative underruns including a long gap near the end of the first run.

## Portal .19 queue tests

The timed Portal path keeps ordered swaps, automatic Android timestamps and the original display deadline checks. At 60 Hz it starts 4 ms after the frame timestamp and tests offsets up to 10 ms in 1.5 ms steps. The pacer uses 24 completed swap-to-display observations per decision. It ignores six samples after switching to let the native timestamp ring catch up. It holds a phase when at least 14 samples are under 1.5 refresh periods, penalizes waits above two periods, and gives a tight CPU deadline or backlog priority. Repeated slow submissions return it to the initial phase. Changes in the input can restart the search even after a successful run at the latest phase.

One pre-release .19 burst took 1.217 seconds and failed the stall check. After addressing phase recovery when input changed, the final seven focused tests passed. All three moving-texture passes showed every frame with medians of 20.95–21.37 ms. Continuous synthetic median remained high at 35.87 ms. The installed package matched SHA-256 `0a63ba81f5afc913e8bcd89e69f4de016f62bbab36ffb40e8f194980bf8f6bd4`.

### Live .19

Across 62.152 seconds, the SDK returned 2,736 fresh frames, 13 were superseded, and all 2,723 swaps had distinct presentations. The fastest two seconds delivered all 109 frames at 54.34 FPS. SurfaceFlinger also reported zero drops or late acquisitions in an overlapping 1,341-frame sample. Queue p50 / p95 / p99 was 31.73 / 41.42 / 52.05 ms. The workload differed from the .18 session. Neither live run met the 25 ms median target.

## Portal .20 queue tests

The Portal now requests immediate presentation with the current monotonic time just before swapping. This also covers forced draws, pacing changes on an existing window and fallback from native timestamp reads. If the extension is absent or the first request fails, Android continues assigning automatic timestamps. Once explicit timestamps have started, a failure uses the renderer fallback to avoid another swap with a stale value. Each new EGL window starts independently. The first tested phase is still 4 ms at 60 Hz, followed by 8.5, 10, 7 and 5.5 ms. Predicted display times are never submitted as queue times.

The .20 request-to-display interval includes work between requesting presentation and posting the buffer. SurfaceFlinger TimeStats measures post-to-display separately. A gap in the SDK output, a fresh frame superseded before swapping, and a buffer lost after a successful EGL swap are distinct events.

### Verification

The first .20 candidate reached the median target but lost three frames in one synthetic burst. The revised build flushes pending graphics work without a fence wait before submission. When a draw and swap exceed a refresh period, it separates the next draw from the previous completion by up to half a refresh, bounded by the current frame deadline. This keeps an already scheduled callback from immediately producing another buffer after a stall.

48 unit tests passed in each of the debug and release variants. The 38 physical test cases passed across runs. The initial full run passed 37 and failed the burst test. After the revision, the affected graphics, playback and retirement tests were rerun. One comparison did not find its test surface. Repeating the isolated comparison with the installed client stopped succeeded.

| Final production-path synthetic workload | Request to display p50 | p95 | Observations |
| --- | ---: | ---: | --- |
| Continuous, standard GL | 21.70 ms | 24.11 ms | 127 frames, zero long gaps |
| Continuous, legacy EGL | 21.86 ms | 23.57 ms | 127 frames, zero long gaps |
| Continuous, timed EGL | 19.70 ms | 20.57 ms | 127 frames, zero long gaps |
| Mixed 24 to 60 FPS, six passes | 21.84–22.48 ms | 23.63–23.96 ms | 216/216 sparse and 366/366 burst frames, zero long burst gaps |

The six burst spans were 997.33–1,001.05 ms. Native swap-to-display medians were 21.8–22.5 ms in these runs. The signed package installed in place over .19 with version code 40 and matched SHA-256 `7b0e042e4e6ed23c4a080ff979b937ce3dae7a4656c8440409aceac6d9846198`. The existing login and renderer selection remained intact.

### Live .20

| Session | Fresh | Superseded | Swaps | Distinct presentations | Median | p95 | p99 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| Mostly 24 FPS over 62.068 s | 1,412 | 0 | 1,412 | 1,366 | 35.88 ms | 55.42 ms | 57.26 ms |
| Game over 42.320 s | 2,165 | 2 | 2,163 | 2,161 | 20.86 ms | 24.97 ms | 40.37 ms |
| Fastest 6.014 s of game | 345 | 0 | 345 | 345 | 20.76 ms | 21.56 ms | 21.78 ms |

The best high-rate interval was close to 57.4 FPS at an 8.5 ms draw offset. In the lower-rate sample, only 491 frames appeared in the independent post-to-display histogram, with a 22 ms median. That subset does not cover the full interval. Explicit timestamps coincided with missing presentations in the longer trace, so .21 restores Android's automatic buffer timing.

## Portal .21 queue tests

The timed Portal renderer uses swap interval one, Android's automatic timestamps and a nonblocking flush before swap. The SDK can also redraw an old image on a timeout. That work is flushed without swapping. The stall guard keeps a callback already waiting behind a busy swap from submitting a second buffer immediately. Standard GL and the previous EGL option remain available.

The controller now measures the position of each swap within a refresh by removing whole periods from its measured swap-to-display time. Over 24 observations, 13 early or late samples move the draw later or earlier. In between it holds steady. At 60 Hz the normal range is 4–10.5 ms, including 8.5 ms. Deadline headroom, backlog recovery and sustained slow swaps can override the offset. This avoids scanning every phase each time the display adds a refresh. The native ring still measures actual time, including any whole refreshes.

### Controlled .21 measurements

The continuous full-rate EGL test had 127 valid rows with a 19.50 ms median, 21.66 ms p95 and 21.96 ms p99. The independent EGL swap-entry median was 21.1 ms. The moving-texture test presented all 291 submitted frames. All 183 burst frames appeared with no intervals longer than 24.5 ms. The three spans were 1,000.78, 1,001.06 and 998.04 ms. Per-pass queue medians ranged from 19.01 to 20.25 ms. Burst-only medians ranged from 18.77 to 19.57 ms.

All 48 unit tests passed in both debug and release. All 38 isolated physical tests passed in one run. The signed .21 update installed in place over .20 and reconnected to the same PC on timed EGL. The installed APK matched SHA-256 `ac616f2116e5d5961a9deeaf91539640c219c420604f5e8be2facbea5795edb9`.

### Live .21

Android's automatic buffer timestamp to actual presentation measures local queue latency. Controller, host, network, decode and the time before buffer submission are outside that interval. The table matches SDK and EGL counter deltas against overlapping, deduplicated SurfaceFlinger records for the stream's video layer. The burst rows are subsets of the first run.

| Interval | SDK fresh | Superseded before swap | EGL swaps | Distinct presentations | Median | p95 | p99 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 62.096 s at 53.82 displayed FPS | 3,346 | 4 | 3,342 | 3,342 | 21.25 ms | 37.85 ms | 39.20 ms |
| Fastest 6.005 s at 57.12 FPS | 343 | 0 | 343 | 343 | 36.45 ms | 37.86 ms | 38.23 ms |
| Fastest 2.001 s at 57.97 FPS | 116 | 0 | 116 | 116 | 36.95 ms | 38.01 ms | 38.43 ms |
| Follow-up 36.160 s at 35.29 FPS | 1,278 | 1 | 1,276 | 1,276 | 20.56 ms | 24.14 ms | 36.94 ms |
| Fastest 2.003 s of follow-up at 57.41 FPS | 115 | 0 | 115 | 115 | 20.33 ms | 21.31 ms | 21.49 ms |

The follow-up ended with a one-frame difference between fresh minus superseded and swaps. Counters are sampled independently, so that frame is unaccounted for before submission. Across both intervals all 4,618 swaps matched distinct presentations. No invalid or nonmonotonic timestamps appeared. Android's separate TimeStats sample covered 3,427 frames during the first recording, with zero drops, zero late acquisitions and a binned post-to-display median of 20 ms.

The median met the 25 ms target in both runs. The first run had 1,863 of 3,342 frames under 25 ms, compared with 1,228 of 1,276 in the follow-up. The previous .17 burst displayed 232 of 287 swaps. Workloads varied across versions. These results show the ordered queue can preserve fast bursts, but latency still varies by about one refresh. During the two fastest two-second intervals the draw offset was roughly 8.5 ms in both. Median buffer-ready delay was 10.10 vs 4.28 ms, and median ready-to-display time was 26.93 vs 15.99 ms. The local display path contributed to the slower burst even with comparable source rates. These timings cannot separate driver, GPU and compositor scheduling costs.

Keep timed EGL experimental. The first run ended at 249,344 KiB PSS, the second at 248,796 KiB, both at thermal status 0. Android reported 110% process CPU in both snapshots. The log showed the mixer opened with no observed restart or EGL fallback. These short runs do not establish long-term stability, an audio or input latency improvement, or a matched CPU comparison.

## Portal .22 burst tests

### Where the extra refresh started

In the full .21 gaming trace, 1,536 of 3,508 distinct presentations took over 30 ms. Of those, 1,503 belonged to runs that began with a submission gap over 24.2 ms or one frame after one. This analysis includes the overlapping history outside the matched counter interval. Inside the matched 62.096 seconds, 1,455 of 3,342 took over 30 ms. A 30 ms threshold separates the two observed clusters near 20 and 37 ms. It is a proxy for an extra display refresh, not a count of dropped frames.

After a gap a fresh buffer can miss the compositor latch. At close to 60 FPS, ordered swaps can then remain one refresh behind until another gap. The .21 controller used the remainder after removing whole periods, so both clusters could look on time. A gap in submissions does not by itself identify a network, host, SDK or GPU cause.

### Scheduling change

In the paced Portal EGL path, if at least five of the last eight draws were fresh, a repeat or missed tick gives the next draw up to one fifth of a refresh more lead (3.33 ms at 60 Hz). A normal fresh draw returns to the usual phase. The advance respects the initial phase floor, deadline, drain reserve and minimum spacing after a blocked swap. After two slow submissions, the renderer checks whether the pending callback is stale and can request up to two new callbacks before touching the SDK. The timing counters expose both adjustments as `advances` and `rearms`. Swap interval one, automatic timestamps, SDK catch-up policy, standard GL and legacy EGL are unchanged.

### Physical regression tests

The new interruption test uses the moving texture on a continuous surface. Every twelfth tick redraws without submitting. The returning draw sleeps 8 ms and other fresh draws sleep 3 ms. Each pass submits 110 frames over 120 ticks. The first ten submissions warm up the renderer. The remaining 100 start at the first recovery. All submitted buffers must appear, and the final 109 tick intervals must take less than 1.9 s. The existing 24-to-60 FPS test now also requires every frame. The timing test measures both delivery and duration because swap blocking can make a slow run look fast when only post-to-display times are inspected.

| Interrupted burst, three identical passes | Displayed | Over 30 ms after warm-up | Longest run | Post-warm-up median range |
| --- | ---: | ---: | ---: | ---: |
| .21 archived debug APK | 330/330 | 67/300 | 11 frames | 20.04–22.32 ms |
| .22 final candidate | 330/330 | 11/300 | 11 frames | 19.58–20.67 ms |

The .21 delayed counts were 25, 31 and 11. The .22 counts were 11, 0 and 0. Including startup, the .22 per-pass p95 ranged from 39.20 to 46.48 ms. The initial ten frames of each pass remained a source of delay. The controller advanced eight draws per pass. The new scheduling policy reduced the frequency of long waits in this test, while the longest observed run stayed the same.

Two intermediate builds failed the separate 24-to-60 FPS duration check. One was still rearming every other callback during a 1.799 s burst. The final revision tests the age of a second callback as well, with unit coverage for the bound, timely callbacks and reset. A continuous no-gap comparison on the intermediate build also had a 36.20 ms median. The gap-based change cannot undo an already queued refresh during uninterrupted full-rate output without sacrificing a frame or delaying SDK reads.

In the final 24-to-60 FPS test, all 291 submissions appeared. The 183 fast frames had zero intervals longer than 24.5 ms and zero waits over 30 ms. Each 60-interval span lasted 998.98–1,000.60 ms. Burst medians were 19.45–19.67 ms. No callback rearms were needed, so this run did not demonstrate recovery from the earlier stall. In the separate continuous 60 FPS comparison the 126-frame snapshot had zero long gaps but still measured 36.15 / 38.03 / 38.17 ms at p50 / p95 / p99.

51 unit tests passed in each build variant. On the final build 38 of 39 physical tests passed on the first run. The audio jitter probe measured an increase of 492 samples against a limit of 480 with no underrun. All four audio tests passed on retest with no code or threshold changes (312 samples of increase and zero underruns). The signed update installed over .21 with the original certificate and the installed APK matched SHA-256 `94ff68cc3870a610eecc97fd4815cd7fc4739040e1f39e8ad169bb720e92f838`.

### Live .22

Use the stream's SurfaceView, deduplicate overlapping records by automatic request time, and compare distinct presentation timestamps with the EGL swap count between the same two monotonic counter readings. Use the fastest three consecutive sampling intervals by SDK fresh rate for the roughly six-second burst. The >30 ms count includes every frame in the matched interval, without a warm-up exclusion. The .21 samples demonstrate substantial run-to-run variability.

| Session | Distinct presentations / swaps | FPS | p50 / p95 / p99 in ms | Over 30 ms | Longest run |
| --- | ---: | ---: | --- | ---: | ---: |
| .21 original game, 62.096 s | 3,342/3,342 | 53.82 | 21.25 / 37.85 / 39.20 | 1,455 (43.54%) | 66 |
| .21 repeat, 24.069 s | 1,387/1,387 | 57.63 | 20.23 / 32.95 / 37.43 | 75 (5.41%) | 51 |
| .22 game, 62.145 s | 3,551/3,551 | 57.14 | 21.01 / 37.73 / 40.12 | 1,458 (41.06%) | 62 |
| .22 fastest 6.012 s | 352/352 | 58.55 | 20.90 / 37.72 / 39.89 | 144 (40.91%) | 30 |
| .22 repeat, 42.099 s | 2,418/2,418 | 57.44 | 20.88 / 37.75 / 40.54 | 906 (37.47%) | 58 |
| .22 repeat fastest 6.017 s | 353/353 | 58.67 | 20.57 / 37.48 / 39.97 | 93 (26.35%) | 58 |

All 5,969 fresh frames in the two .22 runs were submitted and displayed with no skips or SDK errors. Android TimeStats counted 3,719 frames and zero drops in the overlapping first run. Turning off histogram recording for the repeat left similar tail latency. The gap advance fired 175 and 106 times. No stale callback rearm was observed. There is no clear sustained latency improvement from the .22 one-frame adjustment on its own.

## Portal .23 burst tests

The .23 trial kept more of the refresh available for rendering throughout a burst. When five or more of the last eight draws were fresh, the offset is capped at 24% of a period (4 ms at 60 Hz) during the transition, then 35% (5.83 ms) once at least 24 of the last 32 draws were fresh. The returning draw after a miss targets at most 15% (2.50 ms). Stalled-swap spacing still takes precedence. The offset can grow again when the stream slows. The first forced draw after attaching or resizing the surface arms its next callback after swap to avoid starting with a callback queued behind initial setup. Subsequent draws arm the next callback before SDK rendering as before. No buffer is discarded to shorten the queue.

The first .23 full suite passed 38 of 39 tests. A 24-to-60 FPS pass submitted and displayed all frames but stretched a one-second burst to 1.863 s. Waiting a full period after repeated stalls did not fix it. A diagnostic build stored timing data in memory until each pass ended. At the onset, frames 45 and 46 spent 5.15 and 5.41 ms drawing, followed by 18.87 and 22.75 ms in the flush, swap and timestamp path. Some later draws took 5–6 ms while that path repeatedly cost 19–23 ms. The timing did not isolate an individual driver call.

A surface frame-rate hint passed three transitions, then stalled on a repeat. Resetting the swap interval, temporarily allowing asynchronous swaps during recovery and omitting the extra flush on fresh draws also failed to prevent the stall. These experiments and the per-frame debug trace were discarded. The final path keeps ordered swaps, automatic timestamps, the explicit flush and .22's bounded stale callback checks.

A fixed 4 ms cap during fast motion delivered all 291 mixed frames with no burst gaps, but the continuous median reached 24.94 ms. That led to the separate transition and sustained limits above. The test uses a synthetic feed with zero-timeout redraws. Its stall cannot be inferred solely from live presentation delays.

### Final .23 verification

All 53 unit tests passed in both debug and release. The initial 39-test physical run passed 38 and failed the mixed-rate duration check. After the timing changes, the final APK passed all ten affected tests covering rendering, playback and stream retirement. The other 29 tests were not repeated on the final revision. The signed release installed over .22 as version code 43. The installed APK matched SHA-256 `03aac813432e50ae7dbf348dc7dad8cdcdcf7def849b11016ad43ae1b53c6b18`.

| Final physical workload | Presented | Queue observations |
| --- | ---: | --- |
| Interrupted bursts | 330/330 | 0/300 over 30 ms after warm-up, medians 20.56–20.61 ms. With startup included, one pass had a 37.16 ms p95. |
| 24 to 60 FPS | 291/291 | All 183 burst frames within 30 ms, medians 19.72–21.30 ms, no gaps over 24.5 ms. Spans 999.14–1,000.31 ms. |
| Continuous timed EGL | 126 sampled | 38.36 ms median, 39.98 ms p95, no long gaps. The queue stayed one refresh behind on this synthetic run. |

The interruption test measured 67/300 frames over 30 ms on .21, 11/300 on .22 and 0/300 on .23. The test uses a deterministic feed, but device scheduling still varies between runs. It does not guarantee that the compositor always presents at the first opportunity.

### Live .23 and decision to revert

| Interval | Fresh | Superseded | Presented / swaps | p50 / p95 / p99 in ms | Frames over 30 ms |
| --- | ---: | ---: | ---: | --- | ---: |
| 62.062 s at 48.08 displayed FPS | 2,990 | 6 | 2,984/2,984 | 34.53 / 40.02 / 52.13 | 1,636 (54.83%) |
| Fastest 6.012 s at 59.38 FPS | 357 | 0 | 357/357 | 28.45 / 38.22 / 39.36 | 176 (49.30%) |
| Repeat 32.040 s at 46.72 FPS | 1,499 | 2 | 1,497/1,497 | 24.20 / 39.32 / 43.84 | 709 (47.36%) |
| Repeat fastest 6.001 s at 58.99 FPS | 355 | 1 | 354/354 | 35.95 / 38.55 / 39.69 | 231 (65.25%) |

The fastest two seconds of the first run delivered 120/120 at a median of 21.61 ms, but that did not persist. Both full runs showed longer delayed sequences than .22 and more pre-swap supersessions. Host workloads were variable. The live results did not support retaining the experimental .23 changes.

## Portal .24 correction

The signed update installed in place over .23 and reconnected on timed EGL. It uses the exact .22 renderer and pacing code. The three restored files matched their saved .22 copies byte for byte. The release DEX differed from .22 outside the checksum and signature only in three version strings and the version code. Native libraries matched. The original certificate was verified and the installed SHA-256 was `b8fdfcefaed241e21eaafb1bc85b926e2fe6291c607517963a7d73fe2fab8775`. All 51 unit tests passed in debug and release. The .22 physical results above cover the restored renderer. The entire device suite was not repeated for this version bump.

### Live .24 verification

In the 60.116 s matched interval, the SDK supplied 3,336 fresh frames. Catch-up superseded 40 before swap (1.20%). All 3,296 swaps had distinct, increasing display timestamps. The average displayed rate was 54.83 FPS with no SDK errors. The local queue measured **32.48 / 37.56 / 40.57 ms** at p50 / p95 / p99. Of the displayed frames, 1,689 (51.24%) exceeded 30 ms. The longest run was 67. The scheduler advanced 306 draws and rearmed once. There were two slow SDK batches. The fastest 6.013 seconds had 346 fresh frames, four supersessions, 342/342 displayed swaps and a 33.24 ms median. Temporary diagnostics were restored and the stream remained on EGL.

The installed correction preserves every observed post-swap presentation. The extra refresh persists and this run missed the sub-25 ms median target. The same code on .22 had much lower medians in two other live sessions. Comparing active sessions cannot isolate host pacing, decode arrival jitter, graphics driver waits or compositor scheduling. The controlled gap test showed a reduction, but the live outcome does not justify a claim of consistently lower latency or zero skipped source frames. Keep timed EGL experimental.

## Portal .28 frame pacing

After two quiet ticks in a busy stream (at least 27 of the last 32 ticks had a
fresh frame), check for queued frames on the next fresh return. The five-tick
check for slower streams and existing time and read limits still apply.

In PacingReplay, `backlogTicks` counts unblocked display ticks ending with
frames still queued. One simulated hour with jitter and 120 half-second stalls
gave these results before and after the change.

| Source / display (Hz) | Backlog ticks before → after | Probes before → after |
| --- | ---: | ---: |
| 24 / 59.94 | 566 → 566 | 7,897 → 7,897 |
| 59.94 / 59.94 | 7,098 → 2,082 | 21,872 → 22,278 |
| 60 / 59.94 | 8,205 → 3,124 | 22,030 → 22,441 |

At 60 / 59.94 both runs displayed 209,519 frames and skipped 6,481.
The 95th percentile recovery time after long stalls stayed at 200 ms.
Steady 60 / 60 without jitter or stalls displayed all 216,000 frames.
This replay models a producer queue. It cannot measure end-to-end latency.
