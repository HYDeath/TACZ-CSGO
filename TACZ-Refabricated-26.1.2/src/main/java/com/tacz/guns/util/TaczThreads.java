package com.tacz.guns.util;

import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 本模组后台线程一律做成 daemon。
 *
 * <p>JVM 要等最后一个非 daemon 线程结束才退出。26.3 客户端在 {@code Main#main}
 * 返回后会启动 {@code ClientShutdownWatchdog}，睡约 15 秒；进程还在就 dump 线程、
 * 写一份 "Client shutdown from post-main" 崩溃报告，再 {@code System.exit}。
 * 窗口已经关了，玩家看到的就是图标没了、进程还挂着，过一会儿才弹出崩溃报告。
 *
 * <p>{@code SecondOrderDynamics} 的 {@code update()} 是 {@code while (!stop)} 死循环，
 * {@code stop()} 全仓没有调用方；{@code LocalPlayerDataHolder} 的定时池也没有
 * {@code shutdown()}。这两个池如果不是 daemon，关客户端必然触发看门狗。
 * {@code Thread::new} 还会继承创建者的 daemon 属性，静态初始化由谁先触发就随谁。
 */
public final class TaczThreads {
    private TaczThreads() {
    }

    /**
     * @param poolName 线程名前缀，最终形如 {@code tacz-dynamics-1}
     */
    public static ThreadFactory daemonFactory(String poolName) {
        AtomicInteger counter = new AtomicInteger(1);
        return runnable -> {
            Thread thread = new Thread(runnable, poolName + "-" + counter.getAndIncrement());
            thread.setDaemon(true);
            thread.setPriority(Thread.NORM_PRIORITY);
            return thread;
        };
    }
}
