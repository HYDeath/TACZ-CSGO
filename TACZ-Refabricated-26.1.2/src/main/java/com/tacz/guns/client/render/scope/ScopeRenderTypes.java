package com.tacz.guns.client.render.scope;

import com.mojang.blaze3d.pipeline.ColorTargetState;
import com.mojang.blaze3d.pipeline.DepthStencilState;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.RenderPipeline.Builder;
import com.mojang.blaze3d.pipeline.RenderPipeline.Snippet;
import com.mojang.blaze3d.platform.CompareOp;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat.Mode;
import com.tacz.guns.compat.iris.IrisCompat;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Optional;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.rendertype.OutputTarget;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderSetup.OutlineProperty;
import net.minecraft.client.renderer.rendertype.TextureTransform.OffsetTextureTransform;
import net.minecraft.resources.Identifier;

public final class ScopeRenderTypes {
   private static final RenderSetup FAKE_SETUP = RenderSetup.builder(RenderPipelines.GUI_TEXTURED).createRenderSetup();
   private static final Map<RenderType, RenderType> APERTURE_COPY_BODIES = new IdentityHashMap<>();
   private static final Map<Identifier, RenderType> DEPTH_APERTURES = new HashMap<>();
   private static final Map<Identifier, RenderType> DEPTH_CLEANUPS = new HashMap<>();
   private static final Map<Identifier, RenderType> ETCHED_RETICLES = new HashMap<>();
   private static final Map<Identifier, RenderType> RETICLE_BLACKOUTS = new HashMap<>();
   private static final Map<Identifier, RenderType> VISIBLE_RETICLES = new HashMap<>();
   private static final Map<Identifier, RenderType> VIEWMODEL_CUTOUT_TYPES = new HashMap<>();
   private static final Map<Identifier, RenderType> FLASH_TRANSLUCENT_TYPES = new HashMap<>();
   private static final Map<Identifier, RenderType> FLASH_SWIRL_TYPES = new HashMap<>();
   private static boolean apertureScheduledForViewmodel;
   private static final RenderPipeline DEPTH_APERTURE_PIPELINE = createDepthAperturePipeline();
   private static final RenderPipeline DEPTH_CLEANUP_PIPELINE = createDepthCleanupPipeline();
   private static final RenderPipeline ETCHED_RETICLE_PIPELINE = createEtchedReticlePipeline();
   private static final RenderPipeline VISIBLE_RETICLE_PIPELINE = createVisibleReticlePipeline();
   private static final RenderPipeline VIEWMODEL_CUTOUT_PIPELINE = createViewmodelCutoutPipeline();
   private static final RenderPipeline FLASH_TRANSLUCENT_PIPELINE = createFlashTranslucentPipeline();
   private static final RenderPipeline FLASH_SWIRL_PIPELINE = createFlashSwirlPipeline();

   private ScopeRenderTypes() {
   }

   public static void init() {
   }

   public static void beginViewmodelSubmission() {
      apertureScheduledForViewmodel = false;
   }

   public static boolean hasScheduledViewmodelAperture() {
      return apertureScheduledForViewmodel;
   }

   public static RenderType apertureCopy(RenderType base) {
      return APERTURE_COPY_BODIES.computeIfAbsent(base, ScopeRenderTypes::createApertureCopyType);
   }

   public static RenderType depthAperture(Identifier texture) {
      apertureScheduledForViewmodel = true;
      return DEPTH_APERTURES.computeIfAbsent(texture, ScopeRenderTypes::createDepthApertureType);
   }

   public static RenderType depthCleanup(Identifier texture) {
      return DEPTH_CLEANUPS.computeIfAbsent(texture, ScopeRenderTypes::createDepthCleanupType);
   }

   public static RenderType etchedReticle(Identifier texture) {
      return ETCHED_RETICLES.computeIfAbsent(texture, ScopeRenderTypes::createEtchedReticleType);
   }

   public static RenderType reticleBlackout(Identifier texture) {
      return RETICLE_BLACKOUTS.computeIfAbsent(texture, ScopeRenderTypes::createReticleBlackoutType);
   }

   public static RenderType visibleReticle(Identifier texture) {
      return VISIBLE_RETICLES.computeIfAbsent(texture, ScopeRenderTypes::createVisibleReticleType);
   }

   public static RenderType clipForViewmodel(RenderType original, Identifier texture, boolean applies) {
      if (!applies || !apertureScheduledForViewmodel) {
         return original;
      } else {
         return original.hasBlending()
            ? FLASH_TRANSLUCENT_TYPES.computeIfAbsent(texture, ScopeRenderTypes::createFlashTranslucentType)
            : VIEWMODEL_CUTOUT_TYPES.computeIfAbsent(texture, ScopeRenderTypes::createViewmodelCutoutType);
      }
   }

   public static RenderType flashTranslucentClipped(Identifier texture) {
      return FLASH_TRANSLUCENT_TYPES.computeIfAbsent(texture, ScopeRenderTypes::createFlashTranslucentType);
   }

   public static RenderType flashSwirlClipped(Identifier texture) {
      return FLASH_SWIRL_TYPES.computeIfAbsent(texture, ScopeRenderTypes::createFlashSwirlType);
   }

   private static RenderType createApertureCopyType(RenderType base) {
      return new ScopeRenderTypes.DepthCopyRenderType("tacz_scope_body_aperture_copy", base, ScopeDepthCopyState.Operation.APERTURE_COPY);
   }

   private static RenderType createDepthApertureType(Identifier texture) {
      RenderSetup setup = RenderSetup.builder(DEPTH_APERTURE_PIPELINE).withTexture("Sampler0", texture).useLightmap().useOverlay().createRenderSetup();
      RenderType base = RenderType.create("tacz_scope_depth_aperture_base", setup);
      return new ScopeRenderTypes.DepthCopyRenderType("tacz_scope_depth_aperture", base, ScopeDepthCopyState.Operation.BACKUP);
   }

   private static RenderType createDepthCleanupType(Identifier texture) {
      RenderSetup setup = RenderSetup.builder(DEPTH_CLEANUP_PIPELINE)
         .withTexture("Sampler0", texture)
         .withTexture("tacz_DepthBackupSampler", texture)
         .withTexture("tacz_ApertureDepthSampler", texture)
         .withTexture("tacz_PostBodyDepthSampler", texture)
         .useLightmap()
         .useOverlay()
         .createRenderSetup();
      RenderType base = RenderType.create("tacz_scope_depth_cleanup_base", setup);
      return new ScopeRenderTypes.DepthCopyRenderType("tacz_scope_depth_cleanup", base, ScopeDepthCopyState.Operation.RESTORE);
   }

   private static RenderType createEtchedReticleType(Identifier texture) {
      RenderSetup setup = RenderSetup.builder(ETCHED_RETICLE_PIPELINE)
         .withTexture("Sampler0", texture)
         .withTexture("tacz_WorldDepthSampler", texture)
         .withTexture("tacz_ApertureDepthSampler", texture)
         .useLightmap()
         .useOverlay()
         .createRenderSetup();
      RenderType base = RenderType.create("tacz_scope_etched_reticle_base", setup);
      return new ScopeRenderTypes.DepthCopyRenderType("tacz_scope_etched_reticle", base, ScopeDepthCopyState.Operation.MASK);
   }

   private static RenderType createReticleBlackoutType(Identifier texture) {
      RenderSetup setup = RenderSetup.builder(ETCHED_RETICLE_PIPELINE)
         .withTexture("Sampler0", texture)
         .withTexture("tacz_WorldDepthSampler", texture)
         .withTexture("tacz_ApertureDepthSampler", texture)
         .useLightmap()
         .useOverlay()
         .createRenderSetup();
      RenderType base = RenderType.create("tacz_scope_reticle_blackout_base", setup);
      return new ScopeRenderTypes.DepthCopyRenderType("tacz_scope_reticle_blackout", base, ScopeDepthCopyState.Operation.MASK_OUTSIDE);
   }

   private static RenderType createVisibleReticleType(Identifier texture) {
      RenderSetup setup = RenderSetup.builder(VISIBLE_RETICLE_PIPELINE)
         .withTexture("Sampler0", texture)
         .withTexture("tacz_WorldDepthSampler", texture)
         .withTexture("tacz_ApertureDepthSampler", texture)
         .useOverlay()
         .affectsCrumbling()
         .sortOnUpload()
         .setOutline(OutlineProperty.AFFECTS_OUTLINE)
         .createRenderSetup();
      RenderType base = RenderType.create("tacz_scope_visible_reticle_base", setup);
      return new ScopeRenderTypes.DepthCopyRenderType("tacz_scope_visible_reticle", base, ScopeDepthCopyState.Operation.MASK);
   }

   private static RenderType createViewmodelCutoutType(Identifier texture) {
      RenderSetup setup = RenderSetup.builder(VIEWMODEL_CUTOUT_PIPELINE)
         .withTexture("Sampler0", texture)
         .withTexture("tacz_WorldDepthSampler", texture)
         .withTexture("tacz_ApertureDepthSampler", texture)
         .useLightmap()
         .useOverlay()
         .affectsCrumbling()
         .setOutline(OutlineProperty.AFFECTS_OUTLINE)
         .createRenderSetup();
      RenderType base = RenderType.create("tacz_scope_viewmodel_cutout_base", setup);
      return new ScopeRenderTypes.DepthCopyRenderType("tacz_scope_viewmodel_cutout", base, ScopeDepthCopyState.Operation.MASK_OUTSIDE);
   }

   private static RenderType createFlashTranslucentType(Identifier texture) {
      RenderSetup setup = RenderSetup.builder(FLASH_TRANSLUCENT_PIPELINE)
         .withTexture("Sampler0", texture)
         .withTexture("tacz_WorldDepthSampler", texture)
         .withTexture("tacz_ApertureDepthSampler", texture)
         .useLightmap()
         .useOverlay()
         .affectsCrumbling()
         .sortOnUpload()
         .setOutline(OutlineProperty.AFFECTS_OUTLINE)
         .createRenderSetup();
      RenderType base = RenderType.create("tacz_scope_flash_translucent_base", setup);
      return new ScopeRenderTypes.DepthCopyRenderType("tacz_scope_flash_translucent", base, ScopeDepthCopyState.Operation.MASK_OUTSIDE);
   }

   private static RenderType createFlashSwirlType(Identifier texture) {
      RenderSetup setup = RenderSetup.builder(FLASH_SWIRL_PIPELINE)
         .withTexture("Sampler0", texture)
         .withTexture("tacz_WorldDepthSampler", texture)
         .withTexture("tacz_ApertureDepthSampler", texture)
         .setTextureTransform(new OffsetTextureTransform(1.0F, 1.0F))
         .useLightmap()
         .useOverlay()
         .sortOnUpload()
         .createRenderSetup();
      RenderType base = RenderType.create("tacz_scope_flash_swirl_base", setup);
      return new ScopeRenderTypes.DepthCopyRenderType("tacz_scope_flash_swirl", base, ScopeDepthCopyState.Operation.MASK_OUTSIDE);
   }

   private static RenderPipeline createDepthAperturePipeline() {
      RenderPipeline source = RenderPipelines.ENTITY_CUTOUT;
      Builder builder = clonePipeline(source, Identifier.fromNamespaceAndPath("tacz", "pipeline/scope_depth_aperture"));
      builder.withCull(false);
      ColorTargetState sourceColor = source.getColorTargetState();
      builder.withColorTargetState(new ColorTargetState(sourceColor.blendFunction(), 0));
      DepthStencilState sourceDepth = source.getDepthStencilState();
      CompareOp depthTest = sourceDepth == null ? CompareOp.LESS_THAN_OR_EQUAL : sourceDepth.depthTest();
      builder.withDepthStencilState(new DepthStencilState(depthTest, true, -1.0F, -1.0F));
      RenderPipeline pipeline = RenderPipelines.register(builder.build());
      IrisCompat.assignPipelineToIris(pipeline, "HAND", "scope_depth_aperture");
      return pipeline;
   }

   private static RenderPipeline createDepthCleanupPipeline() {
      RenderPipeline source = RenderPipelines.ENTITY_CUTOUT;
      Builder builder = clonePipeline(source, Identifier.fromNamespaceAndPath("tacz", "pipeline/scope_depth_cleanup"));
      builder.withFragmentShader(Identifier.fromNamespaceAndPath("tacz", "core/scope_depth_cleanup"));
      builder.withSampler("tacz_DepthBackupSampler");
      builder.withSampler("tacz_ApertureDepthSampler");
      builder.withSampler("tacz_PostBodyDepthSampler");
      ColorTargetState sourceColor = source.getColorTargetState();
      builder.withColorTargetState(new ColorTargetState(sourceColor.blendFunction(), 0));
      builder.withDepthStencilState(new DepthStencilState(CompareOp.ALWAYS_PASS, true));
      RenderPipeline pipeline = RenderPipelines.register(builder.build());
      IrisCompat.assignPipelineToIris(pipeline, "HAND", "scope_depth_cleanup");
      return pipeline;
   }

   private static RenderPipeline createEtchedReticlePipeline() {
      RenderPipeline source = RenderPipelines.ENTITY_CUTOUT;
      Builder builder = clonePipeline(source, Identifier.fromNamespaceAndPath("tacz", "pipeline/scope_etched_reticle"));
      builder.withFragmentShader(Identifier.fromNamespaceAndPath("tacz", "core/scope_reticle_mask"));
      builder.withSampler("tacz_WorldDepthSampler");
      builder.withSampler("tacz_ApertureDepthSampler");
      builder.withDepthStencilState(new DepthStencilState(CompareOp.ALWAYS_PASS, true));
      RenderPipeline pipeline = RenderPipelines.register(builder.build());
      IrisCompat.assignPipelineToIris(pipeline, "HAND", "scope_etched_reticle");
      return pipeline;
   }

   private static RenderPipeline createVisibleReticlePipeline() {
      RenderPipeline source = RenderPipelines.ENTITY_TRANSLUCENT_EMISSIVE;
      Builder builder = clonePipeline(source, Identifier.fromNamespaceAndPath("tacz", "pipeline/scope_visible_reticle"));
      builder.withFragmentShader(Identifier.fromNamespaceAndPath("tacz", "core/scope_reticle_mask"));
      builder.withSampler("tacz_WorldDepthSampler");
      builder.withSampler("tacz_ApertureDepthSampler");
      builder.withDepthStencilState(new DepthStencilState(CompareOp.ALWAYS_PASS, true));
      RenderPipeline pipeline = RenderPipelines.register(builder.build());
      IrisCompat.assignPipelineToIris(pipeline, "HAND_TRANSLUCENT", "scope_visible_reticle");
      return pipeline;
   }

   private static RenderPipeline createViewmodelCutoutPipeline() {
      Builder builder = clonePipeline(RenderPipelines.ENTITY_CUTOUT, Identifier.fromNamespaceAndPath("tacz", "pipeline/scope_viewmodel_cutout"));
      builder.withFragmentShader(Identifier.fromNamespaceAndPath("tacz", "core/scope_flash_clip"));
      builder.withSampler("tacz_WorldDepthSampler");
      builder.withSampler("tacz_ApertureDepthSampler");
      RenderPipeline pipeline = RenderPipelines.register(builder.build());
      IrisCompat.assignPipelineToIris(pipeline, "HAND", "scope_viewmodel_cutout");
      return pipeline;
   }

   private static RenderPipeline createFlashTranslucentPipeline() {
      Builder builder = clonePipeline(RenderPipelines.ENTITY_TRANSLUCENT, Identifier.fromNamespaceAndPath("tacz", "pipeline/scope_flash_translucent"));
      builder.withFragmentShader(Identifier.fromNamespaceAndPath("tacz", "core/scope_flash_clip"));
      builder.withSampler("tacz_WorldDepthSampler");
      builder.withSampler("tacz_ApertureDepthSampler");
      RenderPipeline pipeline = RenderPipelines.register(builder.build());
      IrisCompat.assignPipelineToIris(pipeline, "HAND_TRANSLUCENT", "scope_flash_translucent");
      return pipeline;
   }

   private static RenderPipeline createFlashSwirlPipeline() {
      Builder builder = clonePipeline(RenderPipelines.ENERGY_SWIRL, Identifier.fromNamespaceAndPath("tacz", "pipeline/scope_flash_swirl"));
      builder.withFragmentShader(Identifier.fromNamespaceAndPath("tacz", "core/scope_flash_clip"));
      builder.withSampler("tacz_WorldDepthSampler");
      builder.withSampler("tacz_ApertureDepthSampler");
      RenderPipeline pipeline = RenderPipelines.register(builder.build());
      IrisCompat.assignPipelineToIris(pipeline, "HAND_TRANSLUCENT", "scope_flash_swirl");
      return pipeline;
   }

   private static Builder clonePipeline(RenderPipeline source, Identifier location) {
      Builder builder = RenderPipeline.builder(new Snippet[0])
         .withLocation(location)
         .withVertexShader(source.getVertexShader())
         .withFragmentShader(source.getFragmentShader())
         .withPolygonMode(source.getPolygonMode())
         .withCull(source.isCull())
         .withVertexFormat(source.getVertexFormat(), source.getVertexFormatMode());
      source.getShaderDefines().flags().forEach(builder::withShaderDefine);
      source.getShaderDefines().values().forEach((name, value) -> copyDefine(builder, name, value));
      source.getSamplers().forEach(builder::withSampler);
      source.getUniforms().forEach(uniform -> {
         if (uniform.textureFormat() == null) {
            builder.withUniform(uniform.name(), uniform.type());
         } else {
            builder.withUniform(uniform.name(), uniform.type(), uniform.textureFormat());
         }
      });
      builder.withColorTargetState(source.getColorTargetState());
      DepthStencilState sourceDepth = source.getDepthStencilState();
      if (sourceDepth == null) {
         builder.withDepthStencilState(Optional.empty());
      } else {
         builder.withDepthStencilState(sourceDepth);
      }

      return builder;
   }

   private static void copyDefine(Builder builder, String name, String value) {
      try {
         if (value.indexOf(46) < 0 && value.indexOf(101) < 0 && value.indexOf(69) < 0) {
            builder.withShaderDefine(name, Integer.parseInt(value));
         } else {
            builder.withShaderDefine(name, Float.parseFloat(value));
         }
      } catch (NumberFormatException ignored) {
         builder.withShaderDefine(name);
      }
   }

   private static final class DepthCopyRenderType extends RenderType {
      private final RenderType wrapped;
      private final ScopeDepthCopyState.Operation operation;

      private DepthCopyRenderType(String name, RenderType wrapped, ScopeDepthCopyState.Operation operation) {
         super(name, ScopeRenderTypes.FAKE_SETUP);
         this.wrapped = wrapped;
         this.operation = operation;
      }

      public void draw(MeshData meshData) {
         ScopeDepthCopyState.begin(this.operation);

         try {
            this.wrapped.draw(meshData);
         } finally {
            ScopeDepthCopyState.end();
         }
      }

      public boolean hasBlending() {
         return this.wrapped.hasBlending();
      }

      public OutputTarget outputTarget() {
         return this.wrapped.outputTarget();
      }

      public int bufferSize() {
         return this.wrapped.bufferSize();
      }

      public VertexFormat format() {
         return this.wrapped.format();
      }

      public Mode mode() {
         return this.wrapped.mode();
      }

      public Optional<RenderType> outline() {
         return this.wrapped.outline();
      }

      public boolean isOutline() {
         return this.wrapped.isOutline();
      }

      public RenderPipeline pipeline() {
         return this.wrapped.pipeline();
      }

      public boolean affectsCrumbling() {
         return this.wrapped.affectsCrumbling();
      }

      public boolean canConsolidateConsecutiveGeometry() {
         return this.wrapped.canConsolidateConsecutiveGeometry();
      }

      public boolean sortOnUpload() {
         return this.wrapped.sortOnUpload();
      }
   }
}
