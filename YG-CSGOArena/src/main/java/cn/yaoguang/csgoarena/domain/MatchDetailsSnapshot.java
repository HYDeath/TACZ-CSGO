package cn.yaoguang.csgoarena.domain;

/**
 * What a client needs about the running match beyond score and clock, for one receiver.
 * Money and seconds that the mode does not have are 0.
 *
 * @param lossMoney what a player of the receiver's team gets for losing this round; 0 when it does not matter
 * @param hitMarker whether the crosshair of a shooter shows his hits
 */
public record MatchDetailsSnapshot(int lossMoney, int maxMoney, int buySeconds, int roundSeconds, boolean hitMarker) {}
