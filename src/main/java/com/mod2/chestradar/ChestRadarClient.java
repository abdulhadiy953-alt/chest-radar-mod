package com.mod2.chestradar;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.EnderChestBlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Map;

public class ChestRadarClient implements ClientModInitializer {
    public static final String MOD_ID = "chestradar";
    private static final int MAX_RANGE = 300;
    private static final double AUTO_OPEN_REACH = 4.5;
    private static final long COOLDOWN_MS = 4000L;

    private static final KeyMapping.Category CATEGORY =
            KeyMapping.Category.register(Identifier.fromNamespaceAndPath(MOD_ID, "main"));

    private static KeyMapping toggleKey;
    private static boolean enabled = true;
    private static int tickCounter = 0;

    private static BlockPos nearestChest = null;
    private static double nearestDistance = Double.MAX_VALUE;
    private static Component cachedHudLine = Component.empty();
    private static final Map<BlockPos, Long> recentlyOpened = new HashMap<>();

    @Override
    public void onInitializeClient() {
        toggleKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.chestradar.toggle",
                InputConstants.Type.KEYBOARD,
                InputConstants.KEY_R,
                CATEGORY
        ));

        ClientTickEvents.END_CLIENT_TICK.register(ChestRadarClient::onClientTick);

        HudElementRegistry.attachElementAfter(
                VanillaHudElements.HOTBAR,
                Identifier.fromNamespaceAndPath(MOD_ID, "hud"),
                ChestRadarClient::extractHud
        );
    }

    private static void onClientTick(Minecraft mc) {
        while (toggleKey.consumeClick()) {
            enabled = !enabled;
            if (mc.player != null) {
                mc.player.displayClientMessage(
                        Component.translatable(enabled ? "msg.chestradar.enabled" : "msg.chestradar.disabled"),
                        true
                );
            }
            if (!enabled) {
                cachedHudLine = Component.empty();
                nearestChest = null;
            }
        }

        if (!enabled || mc.player == null || mc.level == null) {
            return;
        }

        tickCounter++;
        if (tickCounter % 10 == 0) {
            scanChests(mc);
        }

        if (mc.screen == null && mc.gameMode != null && nearestChest != null && nearestDistance <= AUTO_OPEN_REACH) {
            long now = System.currentTimeMillis();
            Long lastTime = recentlyOpened.get(nearestChest);
            if (lastTime == null || now - lastTime > COOLDOWN_MS) {
                recentlyOpened.put(nearestChest.immutable(), now);
                Vec3 hitVec = Vec3.atCenterOf(nearestChest);
                BlockHitResult hit = new BlockHitResult(hitVec, Direction.UP, nearestChest, false);
                mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, hit);
            }
        }
    }

    private static void scanChests(Minecraft mc) {
        BlockPos playerPos = mc.player.blockPosition();
        int playerChunkX = playerPos.getX() >> 4;
        int playerChunkZ = playerPos.getZ() >> 4;
        int chunkRadius = (MAX_RANGE >> 4) + 1;
        double maxDistSq = (double) MAX_RANGE * MAX_RANGE;

        BlockPos bestPos = null;
        double bestDistSq = Double.MAX_VALUE;
        int count = 0;

        for (int cx = playerChunkX - chunkRadius; cx <= playerChunkX + chunkRadius; cx++) {
            for (int cz = playerChunkZ - chunkRadius; cz <= playerChunkZ + chunkRadius; cz++) {
                LevelChunk chunk = mc.level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) continue;

                for (BlockEntity be : chunk.getBlockEntities().values()) {
                    if (be instanceof ChestBlockEntity || be instanceof EnderChestBlockEntity) {
                        BlockPos pos = be.getBlockPos();
                        double distSq = playerPos.distSqr(pos);
                        if (distSq <= maxDistSq) {
                            count++;
                            if (distSq < bestDistSq) {
                                bestDistSq = distSq;
                                bestPos = pos;
                            }
                        }
                    }
                }
            }
        }

        nearestChest = bestPos;
        if (bestPos != null) {
            nearestDistance = Math.sqrt(bestDistSq);
            cachedHudLine = Component.literal(String.format(
                    "Chests (300m): %d | Nearest: %dm (%d, %d, %d)",
                    count, Math.round(nearestDistance), bestPos.getX(), bestPos.getY(), bestPos.getZ()
            ));
        } else {
            nearestDistance = Double.MAX_VALUE;
            cachedHudLine = Component.literal("Chests (300m): 0");
        }
    }

    private static void extractHud(GuiGraphicsExtractor graphics, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        if (!enabled || mc.player == null || mc.gui.hud.isHidden() || cachedHudLine.getString().isEmpty()) {
            return;
        }
        graphics.text(mc.font, cachedHudLine, 8, 8, 0xFFFFD700);
    }
}
