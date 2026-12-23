package com.terrafront.client.model;

import com.terrafront.Terrafront;
import com.terrafront.block.entity.CommandTerminalBlockEntity;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.DefaultedBlockGeoModel;

public class CommandTerminalModel extends DefaultedBlockGeoModel<CommandTerminalBlockEntity> {
    public CommandTerminalModel() {
        super(ResourceLocation.fromNamespaceAndPath(Terrafront.MOD_ID, "command_terminal_table"));
    }
}
