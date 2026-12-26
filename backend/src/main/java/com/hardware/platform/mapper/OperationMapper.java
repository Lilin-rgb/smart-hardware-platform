package com.hardware.platform.mapper;

import com.hardware.platform.dto.OperationVO;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

public interface OperationMapper {

    @Insert("""
            INSERT INTO operation_log(actor, action_name, resource_path, result_code, performed_at)
            VALUES(#{actor}, #{actionName}, #{resourcePath}, #{resultCode}, #{performedAt})
            """)
    void insert(OperationVO operation);

    @Select("""
            SELECT actor, action_name, resource_path, result_code, performed_at
            FROM operation_log ORDER BY id DESC LIMIT #{limit}
            """)
    List<OperationVO> latest(@Param("limit") int limit);

    @Select("SELECT COUNT(*) FROM operation_log WHERE id = 0")
    int checkSchema();
}
