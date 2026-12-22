package com.warfront.client.model;

import com.warfront.Warfront;
import com.warfront.block.entity.CommandTerminalBlockEntity;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.DefaultedBlockGeoModel;

public class CommandTerminalModel extends DefaultedBlockGeoModel<CommandTerminalBlockEntity> {
    public CommandTerminalModel() {
        super(ResourceLocation.fromNamespaceAndPath(Warfront.MOD_ID, "command_terminal_table"));
    }
}
