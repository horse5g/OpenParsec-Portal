package com.example.parsecdemo;

/** One nonblocking SDK reader per live session. The PCM mixer owns output.
 *  Stop is a lifetime barrier before disconnecting or freeing the SDK. */
final class StreamAudioPump {
    private Thread reader;
    private final Runnable prepare;

    StreamAudioPump() { this(() -> {}); }
    StreamAudioPump(Runnable prepare) { this.prepare = prepare; }

    void start(Runnable poll) {
        if (reader != null) return;
        reader = new Thread(() -> {
            try {
                prepare.run();
                while (!Thread.currentThread().isInterrupted()) {
                    poll.run();
                    Thread.sleep(2);
                }
            } catch (InterruptedException done) {
                Thread.currentThread().interrupt();
            }
        }, "StreamAudioPoll");
        reader.setPriority(Thread.NORM_PRIORITY + 2);
        reader.start();
    }

    void stop() {
        if (reader == null) return;
        reader.interrupt();
        boolean interrupted = false;
        while (reader.isAlive()) {
            try { reader.join(); }
            catch (InterruptedException e) { interrupted = true; }
        }
        reader = null;
        if (interrupted) Thread.currentThread().interrupt();
    }
}
