package com.example.totemnull;

import net.fabricmc.fabric.api.creativetab.v1.CreativeModeTabEvents;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Rarity;

public final class ModItems {
    public static final ResourceKey<Item> TOTEM_KEY = ResourceKey.create(
            Registries.ITEM, Identifier.fromNamespaceAndPath(TotemNullMod.MOD_ID, "totem_of_the_null"));

    public static Item TOTEM;

    public static void initialize() {
        TOTEM = Registry.register(
                BuiltInRegistries.ITEM,
                TOTEM_KEY,
                new Item(new Item.Properties().stacksTo(1).rarity(Rarity.EPIC).setId(TOTEM_KEY)));

        CreativeModeTabEvents.modifyOutputEvent(CreativeModeTabs.COMBAT)
                .register(output -> output.accept(TOTEM));
    }
}
