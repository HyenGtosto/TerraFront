package com.terrafront.client.renderer;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.terrafront.block.BuildingCoreBlock;
import com.terrafront.block.entity.BuildingCoreBlockEntity;
import com.terrafront.mission.site.builder.MissionTemplatePlacer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import org.joml.Matrix4f;

/**
 * Renders a Create-style translucent blueprint outline in front of a walking-level Building Core
 * while in BLUEPRINT phase. The main volume covers walking level and above (y >= 0 relative to core),
 * with a subtle wireframe outline at y = -1..0 indicating the embedded floor pad below ground.
 */
public class BuildingCoreOutlineRenderer implements BlockEntityRenderer<BuildingCoreBlockEntity> {

    public BuildingCoreOutlineRenderer(BlockEntityRendererProvider.Context context) {
    }

    @Override
    public boolean shouldRenderOffScreen(BuildingCoreBlockEntity blockEntity) {
        return true;
    }

    @Override
    public int getViewDistance() {
        return 96;
    }

    @Override
    public AABB getRenderBoundingBox(BuildingCoreBlockEntity blockEntity) {
        BlockPos min = blockEntity.getStructureMinCorner();
        Vec3i rotSize = MissionTemplatePlacer.rotatedSize(blockEntity.getCoreType().size(), blockEntity.getStructureRotation());
        return new AABB(min.getX(), min.getY(), min.getZ(),
                min.getX() + rotSize.getX(), min.getY() + rotSize.getY(), min.getZ() + rotSize.getZ()).inflate(1.0D);
    }

    @Override
    public void render(BuildingCoreBlockEntity be, float partialTick, PoseStack poseStack,
                       MultiBufferSource bufferSource, int packedLight, int packedOverlay) {
        if (be.getPhase() != BuildingCoreBlockEntity.PHASE_BLUEPRINT) {
            return;
        }

        BlockPos corePos = be.getBlockPos();
        BlockPos minWorld = be.getStructureMinCorner();
        Vec3i rotSize = MissionTemplatePlacer.rotatedSize(be.getCoreType().size(), be.getStructureRotation());

        float x0 = (float) (minWorld.getX() - corePos.getX());
        float yPad0 = (float) (minWorld.getY() - corePos.getY()); // -1.0F (embedded pad below walking level)
        float y0 = yPad0 + 1.0F; // 0.0F (walking level)
        float z0 = (float) (minWorld.getZ() - corePos.getZ());
        float x1 = x0 + rotSize.getX();
        float y1 = yPad0 + rotSize.getY();
        float z1 = z0 + rotSize.getZ();

        boolean valid = be.isPlacementValidClient();
        float r = valid ? 0.20F : 0.95F;
        float g = valid ? 0.88F : 0.20F;
        float b = valid ? 0.72F : 0.22F;

        double pulse = 0.08D + 0.04D * Math.sin((be.getLevel() != null ? be.getLevel().getGameTime() + partialTick : 0.0F) * 0.12F);
        float fillAlpha = (float) pulse;

        poseStack.pushPose();
        // Translucent filled volume for above-ground structure
        VertexConsumer fill = bufferSource.getBuffer(RenderType.debugFilledBox());
        LevelRenderer.addChainedFilledBoxVertices(poseStack, fill, x0, y0, z0, x1, y1, z1, r, g, b, fillAlpha);

        // Main wireframe bounding box + subtle embedded floor pad wireframe
        VertexConsumer lines = bufferSource.getBuffer(RenderType.lines());
        LevelRenderer.renderLineBox(poseStack, lines, x0, y0, z0, x1, y1, z1, r, g, b, 0.92F);
        LevelRenderer.renderLineBox(poseStack, lines, x0, yPad0, z0, x1, y0, z1, r, g, b, 0.42F);

        // Corner brackets for crisp Create-blueprint feel
        float br = 0.85F;
        drawCornerBrackets(poseStack, lines, x0, y0, z0, x1, y1, z1, br, valid ? 0.55F : 1.0F, valid ? 1.0F : 0.40F, valid ? 0.88F : 0.40F);

        // Facing arrow on walking level
        BlockState state = be.getBlockState();
        Direction facing = state.hasProperty(BuildingCoreBlock.FACING) ? state.getValue(BuildingCoreBlock.FACING) : Direction.SOUTH;
        drawFacingArrow(poseStack, lines, (x0 + x1) * 0.5F, y0 + 0.05F, (z0 + z1) * 0.5F, facing, 1.0F, 1.0F, 1.0F);
        poseStack.popPose();
    }

    private static void drawCornerBrackets(PoseStack poseStack, VertexConsumer consumer,
                                           float x0, float y0, float z0, float x1, float y1, float z1,
                                           float len, float r, float g, float b) {
        PoseStack.Pose pose = poseStack.last();
        Matrix4f m = pose.pose();
        float[][] corners = {
                {x0, y0, z0, 1, 1, 1}, {x1, y0, z0, -1, 1, 1},
                {x0, y0, z1, 1, 1, -1}, {x1, y0, z1, -1, 1, -1},
                {x0, y1, z0, 1, -1, 1}, {x1, y1, z0, -1, -1, 1},
                {x0, y1, z1, 1, -1, -1}, {x1, y1, z1, -1, -1, -1}
        };
        for (float[] c : corners) {
            float cx = c[0], cy = c[1], cz = c[2];
            line(consumer, m, pose, cx, cy, cz, cx + c[3] * len, cy, cz, r, g, b, 1.0F);
            line(consumer, m, pose, cx, cy, cz, cx, cy + c[4] * len, cz, r, g, b, 1.0F);
            line(consumer, m, pose, cx, cy, cz, cx, cy, cz + c[5] * len, r, g, b, 1.0F);
        }
    }

    private static void drawFacingArrow(PoseStack poseStack, VertexConsumer consumer,
                                        float cx, float y, float cz, Direction facing,
                                        float r, float g, float b) {
        PoseStack.Pose pose = poseStack.last();
        Matrix4f m = pose.pose();
        float dx = facing.getStepX();
        float dz = facing.getStepZ();
        float px = -dz;
        float pz = dx;
        float tipX = cx + dx * 2.1F;
        float tipZ = cz + dz * 2.1F;
        float tailX = cx - dx * 0.8F;
        float tailZ = cz - dz * 0.8F;
        line(consumer, m, pose, tailX, y, tailZ, tipX, y, tipZ, r, g, b, 0.95F);
        line(consumer, m, pose, tipX, y, tipZ, tipX - dx * 0.7F + px * 0.55F, y, tipZ - dz * 0.7F + pz * 0.55F, r, g, b, 0.95F);
        line(consumer, m, pose, tipX, y, tipZ, tipX - dx * 0.7F - px * 0.55F, y, tipZ - dz * 0.7F - pz * 0.55F, r, g, b, 0.95F);
    }

    private static void line(VertexConsumer consumer, Matrix4f m, PoseStack.Pose pose,
                             float x0, float y0, float z0, float x1, float y1, float z1,
                             float r, float g, float b, float a) {
        float nx = x1 - x0;
        float ny = y1 - y0;
        float nz = z1 - z0;
        float len = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
        if (len < 1.0E-5F) {
            return;
        }
        nx /= len;
        ny /= len;
        nz /= len;
        consumer.addVertex(m, x0, y0, z0).setColor(r, g, b, a).setNormal(pose, nx, ny, nz);
        consumer.addVertex(m, x1, y1, z1).setColor(r, g, b, a).setNormal(pose, nx, ny, nz);
    }
}
