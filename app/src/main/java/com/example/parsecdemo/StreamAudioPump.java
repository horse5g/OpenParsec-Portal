package com.example.parsecdemo;

/** One thread per nonblocking SDK reader. The PCM mixer owns output.
 *  Stop is a lifetime barrier before disconnecting or freeing the SDK. */
final class StreamAudioPump {
    private Thread reader;
    private final Runnable prepare;
    private final String name;
    private final int intervalMs;

    StreamAudioPump() { this(() -> {}); }
    StreamAudioPump(Runnable prepare) { this("StreamAudioPoll",2,prepare); }
    StreamAudioPump(String name,int intervalMs,Runnable prepare) {
        this.name=name;
        this.intervalMs=intervalMs;
        this.prepare=prepare;
    }

    void start(Runnable poll) {
        if (reader != null) return;
        reader = new Thread(() -> {
            try {
                prepare.run();
                while (!Thread.currentThread().isInterrupted()) {
                    poll.run();
                    Thread.sleep(intervalMs);
                }
            } catch (InterruptedException done) {
                Thread.currentThread().interrupt();
            }
        }, name);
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
