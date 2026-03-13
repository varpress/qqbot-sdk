package qqbot.sdk.api;

/**
 * 富媒体文件类型
 */
public enum MediaFileType {
    IMAGE(1),
    VIDEO(2),
    VOICE(3),
    FILE(4);

    private final int value;

    MediaFileType(int value) {
        this.value = value;
    }

    public int getValue() {
        return value;
    }
}
