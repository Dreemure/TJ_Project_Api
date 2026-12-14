package com.tjxt.tjcourse;

import com.tjxt.tjcourse.Mapper.CourseQueryMapper;
import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.session.Configuration;
import org.junit.jupiter.api.Test;

import java.io.InputStream;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 读侧 SQL 的契约测试。
 *
 * <p>不需要数据库：只验证 XML 能解析、语句名与 Mapper 接口对得上。
 * 它拦住的是"改 XML 时改错 namespace/id"这类低级但很晚才暴露的问题
 * （上线后第一次点分页才发现 500）。</p>
 */
class CourseQueryMapperXmlTest {

    private static final String NAMESPACE = CourseQueryMapper.class.getName();

    @Test
    void queryStatementsAreRegistered() throws Exception {
        Configuration configuration = new Configuration();
        try (InputStream in = getClass().getResourceAsStream("/mapper/CourseQueryMapper.xml")) {
            assertNotNull(in, "缺少 mapper/CourseQueryMapper.xml");
            new XMLMapperBuilder(in, configuration, "CourseQueryMapper.xml",
                    configuration.getSqlFragments()).parse();
        }

        assertTrue(configuration.hasStatement(NAMESPACE + ".selectPublishedPage"),
                "缺少 selectPublishedPage：管理端已上架课程分页会 500");
        assertTrue(configuration.hasStatement(NAMESPACE + ".selectDraftPage"),
                "缺少 selectDraftPage：草稿/下架课程分页会 500");
        assertTrue(configuration.hasStatement(NAMESPACE + ".countPublishedByName"),
                "缺少 countPublishedByName：课程重名校验会失效");
        assertTrue(configuration.hasStatement(NAMESPACE + ".selectCourseStats"),
                "缺少 selectCourseStats：管理端课程统计卡片会 500");
    }
}
