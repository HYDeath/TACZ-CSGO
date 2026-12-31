package com.tacz.guns.api.client.animation;

import com.google.common.collect.Maps;
import net.minecraft.resources.Identifier;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.function.Supplier;
import java.util.function.ToDoubleFunction;

public class AnimationController {
    protected final ArrayList<ObjectAnimationRunner> currentRunners = new ArrayList<>();
    protected final ArrayList<Boolean> blending = new ArrayList<>();
    private final AnimationListenerSupplier listenerSupplier;
    private final ArrayList<Queue<AnimationPlan>> animationQueue = new ArrayList<>();
    protected Map<String, ObjectAnimation> prototypes = Maps.newHashMap();
    protected @Nullable Iterable<Integer> updatingTrackArray = null;
    private @Nullable ToDoubleFunction<String> durations;

    public AnimationController(List<ObjectAnimation> animationPrototypes, AnimationListenerSupplier model) {
        for (ObjectAnimation prototype : animationPrototypes) {
            if (prototype == null) {
                continue;
            }
            prototypes.put(prototype.name, prototype);
        }
        this.listenerSupplier = model;
    }

    /**
     * Makes animations fit a given time.
     *
     * @param durations the seconds an animation has to take, by name; 0 keeps its own length. Null for all
     */
    public void setDurations(@Nullable ToDoubleFunction<String> durations) {
        this.durations = durations;
    }

    /** An animation far off the wanted time only goes part of the way: it would look broken. */
    static float speedFor(double ownSeconds, double wantedSeconds) {
        return wantedSeconds <= 0.0 || ownSeconds <= 0.0 ? 1.0f : (float) Math.clamp(ownSeconds / wantedSeconds, 0.6, 3.0);
    }

    public void providePrototypeIfAbsent(String name, Supplier<ObjectAnimation> supplier) {
        if (!prototypes.containsKey(name)) {
            prototypes.put(name, supplier.get());
        }
    }

    /** A sound of an animation, and how long after its start it comes. */
    public record TimedSound(double seconds, Identifier sound) {}

    /**
     * What an animation sounds like, for somebody who does not see it run.
     *
     * @param wantedSeconds as in {@link #setDurations}
     */
    public List<TimedSound> sounds(String name, double wantedSeconds) {
        ObjectAnimation animation = prototypes.get(name);
        ObjectAnimationSoundChannel channel = animation == null ? null : animation.getSoundChannel();
        if (channel == null || channel.content == null) return List.of();
        float speed = speedFor(animation.getMaxEndTimeS(), wantedSeconds);
        List<TimedSound> all = new ArrayList<>();
        for (int i = 0; i < channel.content.keyframeTimeS.length; i++) {
            all.add(new TimedSound(channel.content.keyframeTimeS[i] / speed, channel.content.keyframeSoundName[i]));
        }
        return all;
    }

    public boolean containPrototype(String name) {
        return prototypes.containsKey(name);
    }

    @Nullable
    /** 任意轨道上是否有动画（在播或停在某一帧）。一个都没有时，模型就是绑定姿势。 */
    public boolean hasAnyAnimation() {
        for (ObjectAnimationRunner runner : currentRunners) {
            if (runner != null) {
                return true;
            }
        }
        return false;
    }

    public ObjectAnimationRunner getAnimation(int track) {
        if (track >= currentRunners.size()) {
            return null;
        }
        return currentRunners.get(track);
    }

    public void removeAnimation(int track) {
        if (track < currentRunners.size()) {
            currentRunners.set(track, null);
        }
        if (track < animationQueue.size()) {
            animationQueue.set(track, null);
        }
    }

    public void queueAnimation(int track, Queue<AnimationPlan> queue) {
        // 确保数组长度正确
        for (int i = animationQueue.size(); i <= track; i++) {
            animationQueue.add(null);
        }
        animationQueue.set(track, queue);
        if (queue != null) {
            AnimationPlan plan = null;
            while (plan == null && !queue.isEmpty()) {
                plan = queue.poll();
            }
            if (plan != null) {
                run(track, plan.animationName, plan.playType, plan.transitionTimeS);
            }
        }
    }

    public void runAnimation(int track, String animationName, ObjectAnimation.PlayType playType, float transitionTimeS) {
        // 运行单个动画的时候视为执行一个只有一个动画的动画队列，因此需要清理旧的队列。
        if (track < animationQueue.size()) {
            animationQueue.set(track, null);
        }
        run(track, animationName, playType, transitionTimeS);
    }

    synchronized private void run(int track, String animationName, ObjectAnimation.PlayType playType, float transitionTimeS) {
        ObjectAnimation prototype = prototypes.get(animationName);
        if (prototype == null) {
            return;
        }
        // 确保数组长度正确
        for (int i = currentRunners.size(); i <= track; i++) {
            currentRunners.add(null);
        }

        ObjectAnimation animation = new ObjectAnimation(prototype);
        animation.applyAnimationListeners(listenerSupplier);
        animation.playType = playType;
        ObjectAnimationRunner runner = new ObjectAnimationRunner(animation);
        runner.setProgressNs(0);
        if (durations != null) runner.setSpeed(speedFor(animation.getMaxEndTimeS(), durations.applyAsDouble(animationName)));
        runner.run();

        ObjectAnimationRunner oldRunner = currentRunners.get(track);
        if (transitionTimeS > 0) {
            if (oldRunner != null) {
                oldRunner.transition(runner, (long) (transitionTimeS * 1e9));
            } else {
                currentRunners.set(track, runner);
            }
        } else {
            currentRunners.set(track, runner);
        }
    }

    public void setBlending(int track, boolean blend) {
        // 确保数组长度正确
        for (int i = blending.size(); i <= track; i++) {
            blending.add(false);
        }
        blending.set(track, blend);
    }

    public @Nullable Iterable<Integer> getUpdatingTrackArray() {
        return updatingTrackArray;
    }

    public void setUpdatingTrackArray(@Nullable Iterable<Integer> updatingTrackArray) {
        this.updatingTrackArray = updatingTrackArray;
    }

    synchronized public void update() {
        // 如果有 updatingTrackArray，则按照 updatingTrackArray 指定的顺序更新，否则从低到高更新。
        if (updatingTrackArray != null) {
            updatingTrackArray.forEach(track -> this.updateByTrack(track, false));
        } else {
            for (int i = 0; i < currentRunners.size(); i++) {
                updateByTrack(i, false);
            }
        }
    }

    synchronized public void updateSoundOnly() {
        for (int i = 0; i < currentRunners.size(); i++) {
            updateByTrack(i, true);
        }
    }

    private void updateByTrack(int track, boolean isSoundOnly) {
        if (track >= currentRunners.size()) {
            return;
        }
        boolean blend = track < blending.size() ? blending.get(track) : false;
        ObjectAnimationRunner runner = currentRunners.get(track);
        if (runner == null) {
            return;
        }
        //更新当前动画runner
        if (runner.isRunning() || runner.isHolding() || runner.isPausing() || runner.isTransitioning()) {
            if (isSoundOnly) {
                runner.updateSoundOnly();
            } else {
                runner.update(blend);
            }
        }
        //更新过渡目标动画runner，并且如果过渡已经完成，将其塞进currentRunners
        if (runner.getTransitionTo() != null) {
            if (isSoundOnly) {
                runner.getTransitionTo().updateSoundOnly();
            } else {
                runner.getTransitionTo().update(blend);
            }
            if (!runner.isTransitioning()) {
                currentRunners.set(track, runner.getTransitionTo());
                runner = runner.getTransitionTo();
            }
        }
        // 如果动画结束，检查队列是否有下一个动画，有则播放
        if ((runner.isHolding() || runner.isStopped()) && !runner.isTransitioning()) {
            if (track < animationQueue.size()) {
                Queue<AnimationPlan> queue = animationQueue.get(track);
                if (queue != null) {
                    AnimationPlan plan = null;
                    while (plan == null && !queue.isEmpty()) {
                        plan = queue.poll();
                    }
                    if (plan != null) {
                        run(track, plan.animationName, plan.playType, plan.transitionTimeS);
                    }
                }
            }
        }
    }
}
