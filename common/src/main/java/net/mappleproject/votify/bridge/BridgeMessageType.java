package net.mappleproject.votify.bridge;

public enum BridgeMessageType {
    DISPATCH_VOTE((byte) 1),
    FLUSH_QUEUE((byte) 2),
    VOTE_PARTY_CELEBRATE((byte) 3);

    private final byte id;

    BridgeMessageType(byte id) {
        this.id = id;
    }

    public byte getId() {
        return id;
    }

    public static BridgeMessageType fromId(byte id) {
        for (BridgeMessageType type : values()) {
            if (type.id == id) {
                return type;
            }
        }
        return null;
    }
}
