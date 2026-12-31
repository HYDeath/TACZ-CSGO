package cn.yaoguang.taczbridge.throwables;

/**
 * How much of its room a smoke fills at which age: it fills its cells in their order, thins from the last one on, and
 * after a blast it is away for a while. The client reckons in the same way (SmokeCourse there), so that nobody is
 * hidden where no smoke is seen. All times in ticks. There is no source for how fast it grows and thins.
 */
public final class SmokeCourse {
    static final int GROWS = 20;
    static final int THINS = 30;
    /** So much smoke on the way hides what lies behind it, in blocks. */
    public static final double HIDES = 2.5;

    private SmokeCourse() {}

    /**
     * @param apart from which age on it is driven apart, -1 if never
     * @param back  at which age it begins to flow back
     * @return how many of {@code count} cells are filled
     */
    public static int filled(int count, int age, int apart, int back, int duration) {
        if (age >= duration || apart >= 0 && age >= apart && age < back) return 0;
        double grows = Math.min(1.0, (age - (apart >= 0 && age >= back ? back : 0)) / (double) GROWS);
        double grown = 1.0 - (1.0 - grows) * (1.0 - grows);
        return (int) Math.ceil(count * Math.min(grown, (duration - age) / (double) THINS));
    }
}
