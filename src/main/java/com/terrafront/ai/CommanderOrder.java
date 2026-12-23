package com.terrafront.ai;

/**
 * Tactical formation orders broadcast by {@link com.terrafront.entity.pillager.PillagerCommanderEntity}
 * to nearby allied Terrafront Pillager units and applied to melee engagement caps.
 */
public enum CommanderOrder {
    NONE((byte) 0),
    OFFENSIVE((byte) 1),
    DEFENSIVE((byte) 2);

    private final byte id;

    CommanderOrder(byte id) {
        this.id = id;
    }

    public byte id() {
        return this.id;
    }

    public static CommanderOrder byId(byte id) {
        return switch (id) {
            case 1 -> OFFENSIVE;
            case 2 -> DEFENSIVE;
            default -> NONE;
        };
    }
}
