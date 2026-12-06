package com.example.totemnull;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.resources.Identifier;

/** Touches : O = invoquer 10 gardes, I = donner un ordre (puis écrire dans le chat). */
public class TotemNullClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        KeyMapping.Category category = KeyMapping.Category.register(
                Identifier.fromNamespaceAndPath(TotemNullMod.MOD_ID, "main"));

        KeyMapping summonKey = KeyMappingHelper.registerKeyMapping(
                new KeyMapping("key.totemnull.summon", InputConstants.Type.KEYSYM, InputConstants.KEY_O, category));
        KeyMapping orderKey = KeyMappingHelper.registerKeyMapping(
                new KeyMapping("key.totemnull.order", InputConstants.Type.KEYSYM, InputConstants.KEY_I, category));

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (summonKey.consumeClick()) {
                if (client.player != null) client.player.connection.sendCommand("totemnull summon");
            }
            while (orderKey.consumeClick()) {
                if (client.player != null) client.player.connection.sendCommand("totemnull listen");
            }
        });
    }
}
