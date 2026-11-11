package cn.sh1rocu.tacz.compat.forgeconfig.common;

import com.electronwill.nightconfig.core.CommentedConfig;
import com.electronwill.nightconfig.core.file.CommentedFileConfig;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * 26.1.2 最小 shim：Forge Config API Port 无 26.1.2 版本，
 * 此实现直接基于 night-config 读写 toml，仅覆盖 TACZ 用到的 API 子集
 * （comment/push/pop/define/defineInRange/defineEnum/build，Value.get/set/save/getDefault）。
 */
public class ForgeConfigSpec implements cn.sh1rocu.tacz.compat.forgeconfig.fml.config.IConfigSpec<ForgeConfigSpec> {
    private final List<ConfigValue<?>> entries;
    private CommentedConfig data;
    private CommentedFileConfig fileConfig;
    private boolean loaded = false;

    private ForgeConfigSpec(List<ConfigValue<?>> entries) {
        this.entries = entries;
    }

    public boolean isLoaded() {
        return loaded;
    }

    public void acceptConfig(CommentedConfig data) {
        this.data = data;
        if (data instanceof CommentedFileConfig cfc) {
            this.fileConfig = cfc;
        }
        applyDefaults();
        this.loaded = true;
    }

    /** 加载（或创建）toml 文件并应用默认值。 */
    public void load(Path file) {
        try {
            Files.createDirectories(file.getParent());
        } catch (Exception ignored) {
        }
        CommentedFileConfig cfg = CommentedFileConfig.builder(file).sync().build();
        cfg.load();
        acceptConfig(cfg);
        cfg.save();
    }

    private void applyDefaults() {
        for (ConfigValue<?> value : entries) {
            value.spec = this;
            if (!data.contains(value.path)) {
                data.set(value.path, value.serialize(value.defaultValue));
            }
            if (value.comment != null && data instanceof CommentedConfig cc) {
                cc.setComment(value.path, value.comment);
            }
        }
    }

    public void save() {
        if (fileConfig != null) {
            fileConfig.save();
        }
    }

    Object rawGet(List<String> path) {
        return data == null ? null : data.get(path);
    }

    void rawSet(List<String> path, Object v) {
        if (data != null) {
            data.set(path, v);
            save();
        }
    }

    public static class Builder {
        private final Deque<String> currentPath = new ArrayDeque<>();
        private final List<ConfigValue<?>> entries = new ArrayList<>();
        private String pendingComment;

        public Builder comment(String... comment) {
            this.pendingComment = String.join("\n", comment);
            return this;
        }

        public Builder push(String path) {
            currentPath.addLast(path);
            return this;
        }

        public Builder pop() {
            currentPath.pollLast();
            return this;
        }

        private List<String> path(String name) {
            List<String> p = new ArrayList<>(currentPath);
            p.add(name);
            return p;
        }

        private <V extends ConfigValue<?>> V add(V value) {
            value.comment = pendingComment;
            pendingComment = null;
            entries.add(value);
            return value;
        }

        public BooleanValue define(String name, boolean defaultValue) {
            return add(new BooleanValue(path(name), defaultValue));
        }

        @SuppressWarnings("unchecked")
        public <T> ConfigValue<T> define(String name, T defaultValue) {
            return add(new ConfigValue<>(path(name), defaultValue));
        }

        public IntValue defineInRange(String name, int defaultValue, int min, int max) {
            return add(new IntValue(path(name), defaultValue, min, max));
        }

        public DoubleValue defineInRange(String name, double defaultValue, double min, double max) {
            return add(new DoubleValue(path(name), defaultValue, min, max));
        }

        public <E extends Enum<E>> EnumValue<E> defineEnum(String name, E defaultValue) {
            return add(new EnumValue<>(path(name), defaultValue));
        }

        public ForgeConfigSpec build() {
            return new ForgeConfigSpec(entries);
        }
    }

    public static class ConfigValue<T> {
        final List<String> path;
        final T defaultValue;
        String comment;
        ForgeConfigSpec spec;

        /** raw 与解码后的值放进同一个不可变对象，保证多线程下读到一致的一对。 */
        private record Snapshot<V>(Object raw, V value) {
        }

        private volatile Snapshot<T> snapshot;

        ConfigValue(List<String> path, T defaultValue) {
            this.path = path;
            this.defaultValue = defaultValue;
        }

        Object serialize(Object v) {
            return v;
        }

        @SuppressWarnings("unchecked")
        protected T deserialize(Object raw) {
            return (T) raw;
        }

        public T get() {
            if (spec == null) {
                return defaultValue;
            }
            Object raw = spec.rawGet(path);
            Snapshot<T> current = snapshot;
            if (current != null && current.raw() == raw) {
                return current.value();
            }
            T value;
            if (raw == null) {
                value = defaultValue;
            } else {
                try {
                    value = deserialize(raw);
                } catch (Exception e) {
                    value = defaultValue;
                }
            }
            snapshot = new Snapshot<>(raw, value);
            return value;
        }

        public T getDefault() {
            return defaultValue;
        }

        public void set(T value) {
            snapshot = null;
            if (spec != null) {
                spec.rawSet(path, serialize(value));
            }
        }

        public void save() {
            if (spec != null) {
                spec.save();
            }
        }
    }

    public static class BooleanValue extends ConfigValue<Boolean> {
        BooleanValue(List<String> path, Boolean defaultValue) {
            super(path, defaultValue);
        }
    }

    public static class IntValue extends ConfigValue<Integer> {
        private final int min, max;

        IntValue(List<String> path, Integer defaultValue, int min, int max) {
            super(path, defaultValue);
            this.min = min;
            this.max = max;
        }

        @Override
        protected Integer deserialize(Object raw) {
            int v = ((Number) raw).intValue();
            return Math.max(min, Math.min(max, v));
        }
    }

    public static class DoubleValue extends ConfigValue<Double> {
        private final double min, max;

        DoubleValue(List<String> path, Double defaultValue, double min, double max) {
            super(path, defaultValue);
            this.min = min;
            this.max = max;
        }

        @Override
        protected Double deserialize(Object raw) {
            double v = ((Number) raw).doubleValue();
            return Math.max(min, Math.min(max, v));
        }
    }

    public static class EnumValue<E extends Enum<E>> extends ConfigValue<E> {
        private final Class<E> clazz;

        @SuppressWarnings("unchecked")
        EnumValue(List<String> path, E defaultValue) {
            super(path, defaultValue);
            this.clazz = (Class<E>) defaultValue.getDeclaringClass();
        }

        @Override
        Object serialize(Object v) {
            return v instanceof Enum<?> e ? e.name() : v;
        }

        @Override
        protected E deserialize(Object raw) {
            if (raw instanceof Enum<?>) {
                return clazz.cast(raw);
            }
            return Enum.valueOf(clazz, String.valueOf(raw));
        }
    }
}
