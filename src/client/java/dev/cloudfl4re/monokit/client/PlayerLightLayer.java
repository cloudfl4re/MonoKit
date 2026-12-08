package dev.cloudfl4re.monokit.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.FastColor;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.DyedItemColor;
import net.neoforged.neoforge.client.ClientHooks;

public final class PlayerLightLayer extends RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> {
    private static final EquipmentSlot[] ARMOR_SLOTS = {
            EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET
    };

    private final HumanoidModel<AbstractClientPlayer> innerArmor;
    private final HumanoidModel<AbstractClientPlayer> outerArmor;

    public PlayerLightLayer(RenderLayerParent<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> parent,
                            EntityRendererProvider.Context context) {
        super(parent);
        this.innerArmor = new HumanoidModel<>(context.bakeLayer(ModelLayers.PLAYER_INNER_ARMOR));
        this.outerArmor = new HumanoidModel<>(context.bakeLayer(ModelLayers.PLAYER_OUTER_ARMOR));
    }

    @Override
    public void render(PoseStack poseStack, MultiBufferSource buffer, int packedLight,
                       AbstractClientPlayer player, float limbSwing, float limbSwingAmount,
                       float partialTick, float ageInTicks, float netHeadYaw, float headPitch) {
        if (!PlayerLightRenderer.canCapture()) return;
        if (player.isSpectator() || player.isInvisible()) return;
        var viewer = Minecraft.getInstance().player;
        if (viewer != null && player.isInvisibleTo(viewer)) return;

        var worldPos = player.getPosition(partialTick);
        double bbH = player.getBbHeight();
        double bbW = player.getBbWidth();
        if (!PlayerLightRenderer.isInActiveLightBounds(worldPos.x, worldPos.y + bbH * 0.5, worldPos.z, Math.max(bbH, bbW) + 1.0)) {
            return;
        }
        var captured = PlayerLightRenderer.beginCapture(
                worldPos.x, worldPos.y, worldPos.z, bbH, bbW);

        var skin = player.getSkin().texture();
        var bodyPart = captured.beginPart(skin);
        getParentModel().renderToBuffer(poseStack, bodyPart, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, 0xFFFFFFFF);
        bodyPart.finish();

        for (var slot : ARMOR_SLOTS) {
            captureArmorSlot(poseStack, player, slot, captured);
        }
    }

    private void captureArmorSlot(PoseStack poseStack, AbstractClientPlayer player,
                                  EquipmentSlot slot, PlayerLightRenderer.CapturedPlayer captured) {
        ItemStack stack = player.getItemBySlot(slot);
        if (stack.isEmpty() || !(stack.getItem() instanceof ArmorItem armorItem)) return;
        if (armorItem.getEquipmentSlot() != slot) return;

        boolean usesInner = slot == EquipmentSlot.LEGS;
        HumanoidModel<AbstractClientPlayer> armorModel = usesInner ? innerArmor : outerArmor;
        getParentModel().copyPropertiesTo(armorModel);
        setPartVisibility(armorModel, slot);

        var material = armorItem.getMaterial().value();
        int dyeColor = stack.is(ItemTags.DYEABLE)
                ? FastColor.ARGB32.opaque(DyedItemColor.getOrDefault(stack, -6265536))
                : 0xFFFFFFFF;
        for (var layer : material.layers()) {
            var tex = ClientHooks.getArmorTexture(player, stack, layer, usesInner, slot);
            if (tex == null) continue;
            int tint = layer.dyeable() ? dyeColor : 0xFFFFFFFF;
            var armorPart = captured.beginPart(tex);
            armorModel.renderToBuffer(poseStack, armorPart, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, tint);
            armorPart.finish();
        }
    }

    private static void setPartVisibility(HumanoidModel<AbstractClientPlayer> model, EquipmentSlot slot) {
        model.setAllVisible(false);
        switch (slot) {
            case HEAD -> {
                model.head.visible = true;
                model.hat.visible = true;
            }
            case CHEST -> {
                model.body.visible = true;
                model.rightArm.visible = true;
                model.leftArm.visible = true;
            }
            case LEGS -> {
                model.body.visible = true;
                model.rightLeg.visible = true;
                model.leftLeg.visible = true;
            }
            case FEET -> {
                model.rightLeg.visible = true;
                model.leftLeg.visible = true;
            }
            default -> {}
        }
    }
}
