package com.tacz.guns.csgo.client;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

public final class CsgoToastOverlay {
   private static final Pattern RGB = Pattern.compile("^rgb:([0-9a-fA-F]{6}):([0-9a-fA-F]{6}):(.*)$");
   private static final long ENTER_NS = 300000000L;
   private static final long HOLD_NS = 2400000000L;
   private static final long EXIT_NS = 280000000L;
   private static final int MAX_ACTIVE = 3;
   private static final int TOAST_H = 28;
   private static final int TOAST_GAP = 6;
   private static final Deque<CsgoToastOverlay.Toast> QUEUE = new ArrayDeque<>();
   private static String lastPushed = "";

   private CsgoToastOverlay() {
   }

   public static synchronized void pushFromSnapshot(String raw) {
      if (raw != null && !raw.isBlank()) {
         CsgoToastOverlay.Parsed parsed = parse(raw);
         if (!parsed.text.isBlank() && !parsed.text.equals(lastPushed)) {
            lastPushed = parsed.text;

            while (QUEUE.size() >= 3) {
               QUEUE.removeFirst();
            }

            QUEUE.addLast(new CsgoToastOverlay.Toast(parsed.text, parsed.from, parsed.to, Long.MIN_VALUE));
         }
      } else {
         lastPushed = "";
      }
   }

   public static synchronized void render(GuiGraphicsExtractor g, float partialTick) {
      Minecraft mc = Minecraft.getInstance();
      if (mc.font != null && !(mc.screen instanceof CsgoPanelScreen)) {
         render(g, mc.font, g.guiWidth());
      }
   }

   public static synchronized void render(GuiGraphicsExtractor g, Font font, int screenWidth) {
      long now = System.nanoTime();
      QUEUE.removeIf(toastx -> {
         if (toastx.startedAt == Long.MIN_VALUE) {
            toastx.startedAt = now;
         }

         return now - toastx.startedAt >= 2980000000L;
      });
      if (!QUEUE.isEmpty()) {
         int slot = 0;

         for (CsgoToastOverlay.Toast toast : QUEUE) {
            renderOne(g, font, screenWidth, toast, slot++, now);
         }
      }
   }

   private static void renderOne(GuiGraphicsExtractor g, Font font, int screenWidth, CsgoToastOverlay.Toast toast, int slot, long now) {
      long elapsed = now - toast.startedAt;
      long total = 2980000000L;
      if (elapsed < total) {
         int textWidth = font.width(toast.message);
         int width = Math.min(Math.max(1, screenWidth - 24), Math.max(160, textWidth + 36));
         int startX = -width - 12;
         int centerX = (screenWidth - width) / 2;
         int endX = screenWidth + 12;
         int x;
         float alpha;
         if (elapsed < 300000000L) {
            float t = clamp01((float)elapsed / 3.0E8F);
            float eased = 1.0F - (float)Math.pow(1.0F - t, 3.0);
            x = Math.round(startX + (centerX - startX) * eased);
            alpha = smoothstep(t);
         } else if (elapsed < 2700000000L) {
            x = centerX;
            alpha = 1.0F;
         } else {
            float t = clamp01((float)(elapsed - 300000000L - 2400000000L) / 2.8E8F);
            x = Math.round(centerX + (endX - centerX) * (t * t * t));
            alpha = 1.0F - smoothstep(t);
         }

         int y = 8 + slot * 34;
         g.fill(x, y, x + width, y + 28, alpha(-267315425, alpha));
         g.fill(x, y, x + width, y + 1, alpha(0xFF000000 | toast.from, alpha));
         g.fill(x, y + 28 - 1, x + width, y + 28, alpha(0xFF000000 | toast.to, alpha));
         g.fill(x + 6, y + 7, x + 9, y + 28 - 7, alpha(0xFF000000 | toast.from, alpha));
         drawGradientText(g, font, toast.message, x + 16, y + 10, toast.from, toast.to, alpha);
      }
   }

   private static void drawGradientText(GuiGraphicsExtractor g, Font font, String message, int x, int y, int from, int to, float alpha) {
      int total = Math.max(1, font.width(message));
      int cursor = 0;

      for (int i = 0; i < message.length(); i++) {
         String part = message.substring(i, i + 1);
         float ratio = Math.min(1.0F, (float)cursor / total);
         g.text(font, Component.literal(part), x + cursor, y, alpha(0xFF000000 | mix(from, to, ratio), alpha), false);
         cursor += font.width(part);
      }
   }

   static CsgoToastOverlay.Parsed parse(String raw) {
      String stripped = raw.replaceAll("§[0-9A-FK-ORa-fk-or]", "").trim();
      Matcher matcher = RGB.matcher(stripped);
      return matcher.matches()
         ? new CsgoToastOverlay.Parsed(matcher.group(3).trim(), hex(matcher.group(1)), hex(matcher.group(2)))
         : new CsgoToastOverlay.Parsed(stripped, inferFrom(stripped), inferTo(stripped));
   }

   private static int inferFrom(String text) {
      if (containsAny(text, "失败", "无法", "找不到", "权限", "不完整", "错误")) {
         return 15035243;
      } else if (containsAny(text, "T 阵营", "恐怖", "潜伏")) {
         return 15035243;
      } else if (containsAny(text, "CT", "反恐", "保卫")) {
         return 7452671;
      } else if (containsAny(text, "准备", "成功", "创建", "购买", "确认")) {
         return 3725737;
      } else {
         return containsAny(text, "离开", "取消", "观战") ? 9082789 : 16761415;
      }
   }

   private static int inferTo(String text) {
      if (containsAny(text, "失败", "无法", "找不到", "权限", "不完整", "错误")) {
         return 16478873;
      } else if (containsAny(text, "T 阵营", "恐怖", "潜伏")) {
         return 16747066;
      } else if (containsAny(text, "CT", "反恐", "保卫")) {
         return 4885759;
      } else if (containsAny(text, "准备", "成功", "创建", "购买", "确认")) {
         return 8843372;
      } else {
         return containsAny(text, "离开", "取消", "观战") ? 12964058 : 16769162;
      }
   }

   private static boolean containsAny(String text, String... keys) {
      for (String key : keys) {
         if (text.contains(key)) {
            return true;
         }
      }

      return false;
   }

   private static int hex(String value) {
      return Integer.parseInt(value, 16) & 16777215;
   }

   private static int mix(int from, int to, float ratio) {
      int fr = from >> 16 & 0xFF;
      int fg = from >> 8 & 0xFF;
      int fb = from & 0xFF;
      int tr = to >> 16 & 0xFF;
      int tg = to >> 8 & 0xFF;
      int tb = to & 0xFF;
      int r = Math.round(fr + (tr - fr) * ratio);
      int g = Math.round(fg + (tg - fg) * ratio);
      int b = Math.round(fb + (tb - fb) * ratio);
      return r << 16 | g << 8 | b;
   }

   private static float clamp01(float value) {
      return Math.max(0.0F, Math.min(1.0F, value));
   }

   private static float smoothstep(float value) {
      float v = clamp01(value);
      return v * v * (3.0F - 2.0F * v);
   }

   private static int alpha(int argb, float alpha) {
      int a = Math.round((argb >>> 24 & 0xFF) * Math.max(0.0F, Math.min(1.0F, alpha)));
      return argb & 16777215 | a << 24;
   }

   record Parsed(String text, int from, int to) {
   }

   private static final class Toast {
      private final String message;
      private final int from;
      private final int to;
      private long startedAt;

      private Toast(String message, int from, int to, long startedAt) {
         this.message = message;
         this.from = from;
         this.to = to;
         this.startedAt = startedAt;
      }
   }
}
