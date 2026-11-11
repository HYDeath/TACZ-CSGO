package com.tacz.guns.client.bridge;

final class C4MushroomCloud {
   static final int DURATION_TICKS = 40;
   private static final double STEM_RISE = 0.32;
   private static final double SPREAD_BASE = 1.0;
   private static final double SPREAD_PER_HEIGHT = 0.28;
   private static final int CAP_START_TICK = 10;
   private static final double CAP_GROW = 0.22;
   private static final double CAP_LIFT = 0.6;
   private static final double EXTRA_HEIGHT = 14.0;
   private static final double SCALE = 2.09375;

   private C4MushroomCloud() {
   }

   static double height(int tick) {
      return Math.max(0, tick) * 0.32 * 2.09375;
   }

   static double spread(int tick) {
      return (1.0 + Math.max(0, tick) * 0.32 * 0.28) * 2.09375;
   }

   static boolean capVisible(int tick) {
      return tick > 10;
   }

   static double topRadius(int tick) {
      int grown = tick - 10;
      return grown <= 0 ? 0.0 : grown * 0.22 * 2.09375;
   }

   static double capLift() {
      return 1.2562499999999999;
   }

   static double originLift() {
      return 1.15;
   }

   static double shockwaveMaxRadius() {
      return 26.0;
   }

   static int stemLayers() {
      return 6;
   }

   static int capRings() {
      return 4;
   }

   static double stemCoreSpread() {
      return 0.4;
   }

   static int capDiskPoints() {
      return 12;
   }

   static boolean capIncludesCenter() {
      return true;
   }
}
