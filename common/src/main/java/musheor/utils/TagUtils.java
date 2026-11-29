// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.utils;

import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.util.math.MathHelper;

import java.util.ArrayList;
import java.util.List;

public class TagUtils {

    /** Returns armor slots in order: helmet, chestplate, leggings, boots */
    public static List<ItemStack> getArmorStacks(PlayerEntity player) {
        List<ItemStack> stacks = new ArrayList<>();
        // Armor inventory: 3=helmet, 2=chestplate, 1=leggings, 0=boots
        stacks.add(player.getEquippedStack(EquipmentSlot.HEAD));
        stacks.add(player.getEquippedStack(EquipmentSlot.CHEST));
        stacks.add(player.getEquippedStack(EquipmentSlot.LEGS));
        stacks.add(player.getEquippedStack(EquipmentSlot.FEET));
        return stacks;
    }

    public static ItemStack getMainHandStack(PlayerEntity player) {
        return player.getMainHandStack();
    }

    public static ItemStack getOffHandStack(PlayerEntity player) {
        return player.getOffHandStack();
    }

    /** Returns true if any armor, mainhand, or offhand slot is non-empty */
    public static boolean hasAnyItems(PlayerEntity player) {
        if (!getMainHandStack(player).isEmpty()) return true;
        if (!getOffHandStack(player).isEmpty()) return true;
        for (ItemStack s : getArmorStacks(player)) {
            if (!s.isEmpty()) return true;
        }
        return false;
    }

    /**
     * Interpolates green→yellow→red based on distance.
     * 0m = red (0xFF0000), 100m+ = green (0x00FF00)
     */
    public static int distanceColor(double distance) {
        float t = (float) MathHelper.clamp(distance / 100.0, 0.0, 1.0);
        // t=0 means close (red), t=1 means far (green)
        int r, g;
        if (t < 0.5f) {
            // red → yellow
            r = 255;
            g = (int)(255 * (t * 2));
        } else {
            // yellow → green
            r = (int)(255 * (1 - (t - 0.5f) * 2));
            g = 255;
        }
        return (r << 16) | (g << 8) | 0x00;
    }

    /**
     * Interpolates between two colors (0xRRGGBB) by t in [0,1].
     */
    public static int lerpColor(int colorA, int colorB, float t) {
        int ar = (colorA >> 16) & 0xFF, ag = (colorA >> 8) & 0xFF, ab = colorA & 0xFF;
        int br = (colorB >> 16) & 0xFF, bg = (colorB >> 8) & 0xFF, bb = colorB & 0xFF;
        int r = (int)(ar + (br - ar) * t);
        int g = (int)(ag + (bg - ag) * t);
        int b = (int)(ab + (bb - ab) * t);
        return (r << 16) | (g << 8) | b;
    }

    /** Returns the count string for an item, or empty string if count == 1 */
    public static String getCountLabel(ItemStack stack) {
        if (stack.isEmpty()) return "";
        return stack.getCount() > 1 ? String.valueOf(stack.getCount()) : "";
    }

    /** Returns distance in blocks from local player to target */
    public static double distanceTo(PlayerEntity target) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null) return 0;
        return mc.player.distanceTo(target);
    }

    /** Returns true if player is a Meteor friend */
    public static boolean isFriend(PlayerEntity player) {
        return meteordevelopment.meteorclient.systems.friends.Friends.get().isFriend(player);
    }
}
