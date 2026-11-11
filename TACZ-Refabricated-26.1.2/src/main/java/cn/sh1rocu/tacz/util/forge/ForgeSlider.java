package cn.sh1rocu.tacz.util.forge;

import cn.sh1rocu.tacz.mixin.accessor.AbstractSliderButtonAccessor;
import cn.sh1rocu.tacz.util.ScrollingTextUtil;
import java.text.DecimalFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.util.ARGB;
import net.minecraft.util.Mth;

public class ForgeSlider extends AbstractSliderButton {
   protected Component prefix;
   protected Component suffix;
   protected double minValue;
   protected double maxValue;
   protected double stepSize;
   protected boolean drawString;
   private final DecimalFormat format;

   public ForgeSlider(
      int x,
      int y,
      int width,
      int height,
      Component prefix,
      Component suffix,
      double minValue,
      double maxValue,
      double currentValue,
      double stepSize,
      int precision,
      boolean drawString
   ) {
      super(x, y, width, height, Component.empty(), 0.0);
      this.prefix = prefix;
      this.suffix = suffix;
      this.minValue = minValue;
      this.maxValue = maxValue;
      this.stepSize = Math.abs(stepSize);
      this.value = this.snapToNearest((currentValue - minValue) / (maxValue - minValue));
      this.drawString = drawString;
      if (stepSize == 0.0) {
         precision = Math.min(precision, 4);
         StringBuilder builder = new StringBuilder("0");
         if (precision > 0) {
            builder.append('.');
         }

         while (precision-- > 0) {
            builder.append('0');
         }

         this.format = new DecimalFormat(builder.toString());
      } else if (Mth.equal(this.stepSize, Math.floor(this.stepSize))) {
         this.format = new DecimalFormat("0");
      } else {
         this.format = new DecimalFormat(Double.toString(this.stepSize).replaceAll("\\d", "0"));
      }

      this.updateMessage();
   }

   public ForgeSlider(
      int x, int y, int width, int height, Component prefix, Component suffix, double minValue, double maxValue, double currentValue, boolean drawString
   ) {
      this(x, y, width, height, prefix, suffix, minValue, maxValue, currentValue, 1.0, 0, drawString);
   }

   public double getValue() {
      return this.value * (this.maxValue - this.minValue) + this.minValue;
   }

   public long getValueLong() {
      return Math.round(this.getValue());
   }

   public int getValueInt() {
      return (int)this.getValueLong();
   }

   public void setValue(double value) {
      this.value = this.snapToNearest((value - this.minValue) / (this.maxValue - this.minValue));
      this.updateMessage();
   }

   public String getValueString() {
      return this.format.format(this.getValue());
   }

   public void onClick(MouseButtonEvent event, boolean doubleClick) {
      this.setValueFromMouse(event.x());
   }

   protected void onDrag(MouseButtonEvent event, double dragX, double dragY) {
      super.onDrag(event, dragX, dragY);
      this.setValueFromMouse(event.x());
   }

   public boolean keyPressed(KeyEvent event) {
      int keyCode = event.key();
      boolean flag = keyCode == 263;
      if (flag || keyCode == 262) {
         if (this.minValue > this.maxValue) {
            flag = !flag;
         }

         float f = flag ? -1.0F : 1.0F;
         if (this.stepSize <= 0.0) {
            this.setSliderValue(this.value + f / (this.width - 8));
         } else {
            this.setValue(this.getValue() + f * this.stepSize);
         }
      }

      return false;
   }

   private void setValueFromMouse(double mouseX) {
      this.setSliderValue((mouseX - (this.getX() + 4)) / (this.width - 8));
   }

   private void setSliderValue(double value) {
      double oldValue = this.value;
      this.value = this.snapToNearest(value);
      if (!Mth.equal(oldValue, this.value)) {
         this.applyValue();
      }

      this.updateMessage();
   }

   private double snapToNearest(double value) {
      if (this.stepSize <= 0.0) {
         return Mth.clamp(value, 0.0, 1.0);
      }

      value = Mth.lerp(Mth.clamp(value, 0.0, 1.0), this.minValue, this.maxValue);
      value = this.stepSize * Math.round(value / this.stepSize);
      if (this.minValue > this.maxValue) {
         value = Mth.clamp(value, this.maxValue, this.minValue);
      } else {
         value = Mth.clamp(value, this.minValue, this.maxValue);
      }

      return Mth.map(value, this.minValue, this.maxValue, 0.0, 1.0);
   }

   protected void updateMessage() {
      if (this.drawString) {
         this.setMessage(Component.literal("").append(this.prefix).append(this.getValueString()).append(this.suffix));
      } else {
         this.setMessage(Component.empty());
      }
   }

   protected void applyValue() {
   }

   public void extractWidgetRenderState(GuiGraphicsExtractor guiGraphics, int mouseX, int mouseY, float partialTick) {
      Minecraft mc = Minecraft.getInstance();
      AbstractSliderButtonAccessor accessor = (AbstractSliderButtonAccessor)this;
      guiGraphics.blitSprite(RenderPipelines.GUI_TEXTURED, accessor.tacz$getSprite(), this.getX(), this.getY(), this.width, this.height, ARGB.white(this.alpha));
      guiGraphics.blitSprite(
         RenderPipelines.GUI_TEXTURED,
         accessor.tacz$getHandleSprite(),
         this.getX() + (int)(this.value * (this.width - 8)),
         this.getY(),
         8,
         this.height,
         ARGB.white(this.alpha)
      );
      if (this.drawString) {
         ScrollingTextUtil.renderScrollingString(
            guiGraphics,
            mc.font,
            this.getMessage(),
            this.getX() + 2,
            this.getY(),
            this.getX() + this.width - 2,
            this.getY() + this.height,
            this.active ? 16777215 : 10526880 | Mth.ceil(this.alpha * 255.0F) << 24
         );
      }
   }
}
