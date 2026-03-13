package qqbot.sdk.types;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * QQ Gateway WebSocket 事件负载。op 为操作码（0 Dispatch、1 心跳、6 Resume 等），d 为数据，s 为序号，t 为事件名（如 READY、C2C_MESSAGE_CREATE）；未知字段已忽略。
 */
public class WSPayload {

    @JsonProperty("op")
    private int op;

    @JsonProperty("d")
    private Object d;

    @JsonProperty("s")
    private Integer s;

    @JsonProperty("t")
    private String t;

    public int getOp() {
        return op;
    }

    public void setOp(int op) {
        this.op = op;
    }

    public Object getD() {
        return d;
    }

    public void setD(Object d) {
        this.d = d;
    }

    public Integer getS() {
        return s;
    }

    public void setS(Integer s) {
        this.s = s;
    }

    public String getT() {
        return t;
    }

    public void setT(String t) {
        this.t = t;
    }
}
