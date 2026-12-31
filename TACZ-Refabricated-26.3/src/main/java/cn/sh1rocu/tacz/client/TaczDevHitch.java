package cn.sh1rocu.tacz.client;

/** Names what the client was busy with whenever it did not tick for a while, in every role of a match. */
final class TaczDevHitch {
    private static final long LONG_NANOS = 120_000_000L;

    private static volatile long last;
    private static volatile Thread game;

    private TaczDevHitch() {}

    static void tick() {
        long now = System.nanoTime();
        if (game == null) {
            game = Thread.currentThread();
            Thread watch = new Thread(TaczDevHitch::watch, "tacz-dev-hitch");
            watch.setDaemon(true);
            watch.start();
        } else if (now - last > LONG_NANOS) {
            TaczDevSelfCheck.log("no tick for " + (now - last) / 1_000_000L + " ms");
        }
        last = now;
    }

    private static void watch() {
        long told = 0L;
        while (true) {
            try {
                Thread.sleep(15L);
            } catch (InterruptedException stop) {
                return;
            }
            long since = last;
            if (since == 0L || since == told || System.nanoTime() - since < LONG_NANOS) continue;
            told = since;
            StringBuilder all = new StringBuilder("busy with");
            int count = 0;
            for (StackTraceElement at : game.getStackTrace()) {
                String name = at.getClassName();
                if (name.startsWith("java.") || name.startsWith("jdk.") || count++ >= 14) continue;
                all.append(" < ").append(name.substring(name.lastIndexOf('.') + 1)).append('.').append(at.getMethodName()).append(':').append(at.getLineNumber());
            }
            TaczDevSelfCheck.log(all.toString());
        }
    }
}
