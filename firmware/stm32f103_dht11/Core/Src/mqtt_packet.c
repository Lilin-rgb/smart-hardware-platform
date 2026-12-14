#include "mqtt_packet.h"
#include <string.h>

/**
 * 按 MQTT 3.1.1 规范编码「剩余长度（Remaining Length）」字段（每字节 7bit，最高位为延续标志）。
 */
static size_t encode_remaining_length(uint8_t *dst, size_t remaining_len) {
    size_t idx = 0;
    do {
        uint8_t encoded = (uint8_t)(remaining_len % 128U);
        remaining_len /= 128U;
        if (remaining_len > 0U) {
            encoded |= 0x80U;
        }
        dst[idx++] = encoded;
    } while (remaining_len > 0U && idx < 4U);
    return idx;
}

size_t MQTT_BuildConnectPacket(uint8_t *buf,
                               size_t buf_size,
                               const char *client_id,
                               uint16_t keep_alive) {
    if (buf == NULL || client_id == NULL) {
        return 0;
    }

    size_t cid_len = strlen(client_id);
    /* 可变报头固定 10 字节（Protocol Name "MQTT" + Level 4 + Flags 0x02 + KeepAlive 2B） */
    size_t remaining_len = 10U + 2U + cid_len;
    uint8_t rem_bytes[4];
    size_t rem_len_size = encode_remaining_length(rem_bytes, remaining_len);

    size_t total_len = 1U + rem_len_size + remaining_len;
    if (total_len > buf_size) {
        return 0;
    }

    size_t pos = 0;
    buf[pos++] = 0x10U; /* CONNECT 控制报文类型 */
    memcpy(&buf[pos], rem_bytes, rem_len_size);
    pos += rem_len_size;

    /* Protocol Name = "MQTT" */
    buf[pos++] = 0x00U;
    buf[pos++] = 0x04U;
    buf[pos++] = 'M';
    buf[pos++] = 'Q';
    buf[pos++] = 'T';
    buf[pos++] = 'T';

    buf[pos++] = 0x04U; /* Protocol Level = 4 (MQTT 3.1.1) */
    buf[pos++] = 0x02U; /* Connect Flags: Clean Session = 1 */
    buf[pos++] = (uint8_t)((keep_alive >> 8) & 0xFFU);
    buf[pos++] = (uint8_t)(keep_alive & 0xFFU);

    /* Payload: Client Identifier */
    buf[pos++] = (uint8_t)((cid_len >> 8) & 0xFFU);
    buf[pos++] = (uint8_t)(cid_len & 0xFFU);
    memcpy(&buf[pos], client_id, cid_len);
    pos += cid_len;

    return pos;
}

size_t MQTT_BuildPublishPacket(uint8_t *buf,
                               size_t buf_size,
                               const char *topic,
                               const char *payload) {
    if (buf == NULL || topic == NULL || payload == NULL) {
        return 0;
    }

    size_t topic_len = strlen(topic);
    size_t payload_len = strlen(payload);
    size_t remaining_len = 2U + topic_len + payload_len;
    uint8_t rem_bytes[4];
    size_t rem_len_size = encode_remaining_length(rem_bytes, remaining_len);

    size_t total_len = 1U + rem_len_size + remaining_len;
    if (total_len > buf_size) {
        return 0;
    }

    size_t pos = 0;
    buf[pos++] = 0x30U; /* PUBLISH (QoS 0, Retain 0, DUP 0) */
    memcpy(&buf[pos], rem_bytes, rem_len_size);
    pos += rem_len_size;

    buf[pos++] = (uint8_t)((topic_len >> 8) & 0xFFU);
    buf[pos++] = (uint8_t)(topic_len & 0xFFU);
    memcpy(&buf[pos], topic, topic_len);
    pos += topic_len;

    memcpy(&buf[pos], payload, payload_len);
    pos += payload_len;

    return pos;
}

size_t MQTT_BuildPingReqPacket(uint8_t *buf, size_t buf_size) {
    if (buf == NULL || buf_size < 2U) {
        return 0;
    }
    buf[0] = 0xC0U;
    buf[1] = 0x00U;
    return 2U;
}
