package com.hardware.platform.service;

import com.hardware.platform.dto.OperationVO;
import com.hardware.platform.mapper.OperationMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;

@Service
public class OperationService {

    private static final Logger log = LoggerFactory.getLogger(OperationService.class);
    private static final int MAX_PATH_LENGTH = 512;
    private static final int RECENT_LIMIT = 50;
    private final OperationMapper mapper;
    private final Clock clock;

    public OperationService(OperationMapper mapper, Clock clock) {
        this.mapper = mapper;
        this.clock = clock;
    }

    public void record(String actor, String action, String path, int status) {
        String resource = path.substring(0, Math.min(path.length(), MAX_PATH_LENGTH));
        try {
            mapper.insert(new OperationVO(actor, action, resource, status, LocalDateTime.now(clock)));
        } catch (RuntimeException ex) {
            // 审计失败时不能让已完成的业务操作被客户端重试。
            log.warn("操作日志写入失败，操作为 {}", action, ex);
        }
    }

    public List<OperationVO> latest() {
        return mapper.latest(RECENT_LIMIT);
    }

    public void checkSchema() {
        mapper.checkSchema();
    }
}
