package qqbot.sdk.api;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * 消息发送接口响应
 */
public class MessageResponse {
    private String id;
    private Object timestamp; // number | string
    /**
     * QQ 返回的扩展信息，其中可能包含 ref_idx（引用索引）。
     */
    @JsonProperty("ext_info")
    private ExtInfo extInfo;

    public static class ExtInfo {
        @JsonProperty("ref_idx")
        private String refIdx;

        public String getRefIdx() {
            return refIdx;
        }

        public void setRefIdx(String refIdx) {
            this.refIdx = refIdx;
        }
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public Object getTimestamp() {
        return timestamp;
    }

    public void setTimestamp(Object timestamp) {
        this.timestamp = timestamp;
    }

    public ExtInfo getExtInfo() {
        return extInfo;
    }

    public void setExtInfo(ExtInfo extInfo) {
        this.extInfo = extInfo;
    }
}
