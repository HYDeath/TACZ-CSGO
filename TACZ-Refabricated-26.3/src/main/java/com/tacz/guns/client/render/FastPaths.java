package com.tacz.guns.client.render;

/**
 * 渲染提速改动的开关。每一项的结果都必须和旧做法一样，出问题时用启动参数退回旧做法。
 *
 * <p>字段可以在运行中改，方便同一次启动里对比新旧两种做法；只在渲染线程读。</p>
 */
public final class FastPaths {
    /** 枪模型的顶点一次写完、不产生临时对象。{@code -Dtacz.fastcubes=0} 退回旧做法。 */
    public static boolean cubes = enabled("tacz.fastcubes");

    /**
     * 枪模型的顶点直接写进顶点缓冲的内存，不逐个调用 {@code addVertex}。{@code -Dtacz.fastvertices=0} 退回逐个调用。
     * 只在 {@link #cubes} 打开时有用。别的模组改过顶点缓冲、或者光影换了顶点格式时自动不用。
     */
    public static boolean vertices = enabled("tacz.fastvertices");

    /** 高倍镜的黑边合成一个界面元素。{@code -Dtacz.fastscope=0} 退回一行一行画。 */
    public static boolean scopeBlackout = enabled("tacz.fastscope");

    /**
     * 模型零件的位置和旋转不重复算，快照不复制方块列表。{@code -Dtacz.fastsnapshot=0} 退回旧做法。
     *
     * <p>不只管枪身：激光、瞄准镜、枪口位置、poly_mesh 骨骼都用同一个矩阵方法，这些地方画歪了也先关它试试。</p>
     */
    public static boolean snapshot = enabled("tacz.fastsnapshot");

    /** 每个零件的矩阵、每把枪写出的顶点都用新旧两种做法各做一遍再比，不一致就写日志。很慢，只用来查错：{@code -Dtacz.verifycubes=1}。 */
    public static boolean verifyCubes = "1".equals(System.getProperty("tacz.verifycubes"));

    private FastPaths() {
    }

    private static boolean enabled(String name) {
        return !"0".equals(System.getProperty(name));
    }
}
