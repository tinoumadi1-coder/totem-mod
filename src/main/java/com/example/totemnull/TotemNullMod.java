package com.example.totemnull;

import net.fabricmc.api.ModInitializer;

public class TotemNullMod implements ModInitializer {
    public static final String MOD_ID = "totemnull";

    @Override
    public void onInitialize() {
        ModItems.initialize();
        GuardManager.init();
    }
}
