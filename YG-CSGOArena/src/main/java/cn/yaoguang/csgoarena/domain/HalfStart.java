package cn.yaoguang.csgoarena.domain;

/** What the round that is about to start means for sides, money and equipment. */
public enum HalfStart {
    /** An ordinary round. */
    NONE,
    /** A new half: the teams change sides, money and equipment start over. */
    SWAP_SIDES,
    /** An overtime begins: money and equipment start over, the teams stay on their side. */
    KEEP_SIDES;

    /** Money and equipment start over. */
    public boolean resets() { return this != NONE; }
}
