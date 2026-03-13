package qqbot.sdk.api;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * 上传媒体接口响应
 */
public class UploadMediaResponse {
    @JsonProperty("file_uuid")
    private String fileUuid;
    @JsonProperty("file_info")
    private String fileInfo;
    private int ttl;
    private String id;

    public String getFileUuid() {
        return fileUuid;
    }

    public void setFileUuid(String fileUuid) {
        this.fileUuid = fileUuid;
    }

    public String getFileInfo() {
        return fileInfo;
    }

    public void setFileInfo(String fileInfo) {
        this.fileInfo = fileInfo;
    }

    public int getTtl() {
        return ttl;
    }

    public void setTtl(int ttl) {
        this.ttl = ttl;
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }
}
