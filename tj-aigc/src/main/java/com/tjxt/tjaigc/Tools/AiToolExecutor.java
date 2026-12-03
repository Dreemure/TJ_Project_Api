package com.tjxt.tjaigc.Tools;

import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import com.tjxt.tjcommon.Exceptions.BadRequestException;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * 模型工具协议与业务工具之间的适配。
 */
@Component
@RequiredArgsConstructor
public class AiToolExecutor {
    private final CourseTools courseTools;
    private final OrderTools orderTools;

    // 工具描述和参数结构会发送给模型，供它决定调用哪个工具。
    /**
     * 返回模型可调用的工具定义。
     *
     * @return 符合条件的definitions列表
     */
    public List<Map<String, Object>> definitions() {
        Map<String, Object> keyword = Map.of("type", "string");
        Map<String, Object> courseId = Map.of("type", "string");
        Map<String, Object> courseIds =
                Map.of("type", "array", "items", Map.of("type", "string"), "maxItems", 10);
        return List.of(
                definition("searchCourses", "按关键词搜索课程，推荐前先查询", "keyword", keyword),
                definition("courseInfo", "按课程 ID 查询课程信息", "courseId", courseId),
                definition("prePlaceOrder", "用户明确购买时查询订单确认信息，不实际购买", "courseIds", courseIds));
    }

    // 只分发已声明的业务工具，不执行模型生成的任意方法。
    /**
     * 根据工具名称与参数执行一次工具调用。
     *
     * @param name 模型从已注册工具中选择的工具名
     * @param arguments 模型传给工具的参数对象
     * @return 按工具类型返回的课程查询结果或订单确认数据
     */
    public Object execute(String name, JSONObject arguments) {
        return switch (name) {
            case "searchCourses" -> courseTools.searchCourses(arguments.getString("keyword"));
            case "courseInfo" ->
                    courseTools.courseInfo(Long.parseLong(arguments.getString("courseId")));
            case "prePlaceOrder" -> {
                JSONArray ids = arguments.getJSONArray("courseIds");
                if (ids == null) {
                    throw new BadRequestException("请选择 1 至 10 门课程");
                }
                List<Long> courseIds =
                        ids.toJavaList(String.class).stream().map(Long::valueOf).toList();
                yield orderTools.prePlaceOrder(courseIds);
            }
            default -> throw new BadRequestException("不支持的课程工具");
        };
    }

    private Map<String, Object> definition(
            String name, String description, String parameter, Map<String, Object> schema) {
        Map<String, Object> parameters =
                Map.of(
                        "type",
                        "object",
                        "properties",
                        Map.of(parameter, schema),
                        "required",
                        List.of(parameter));
        Map<String, Object> function =
                Map.of("name", name, "description", description, "parameters", parameters);
        return Map.of("type", "function", "function", function);
    }
}
