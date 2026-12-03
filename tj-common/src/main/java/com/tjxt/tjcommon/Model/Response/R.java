package com.tjxt.tjcommon.Model.Response;

import com.tjxt.tjcommon.Constants.Constant;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import org.slf4j.MDC;

import static com.tjxt.tjcommon.Constants.ErrorInfo.Code.FAILED;
import static com.tjxt.tjcommon.Constants.ErrorInfo.Code.SUCCESS;
import static com.tjxt.tjcommon.Constants.ErrorInfo.Msg.OK;


/**
 * 统一 API 响应结果封装。
 * 职责：标准化前后端交互格式，包含业务状态码（code）、提示信息（msg）、数据载荷（data）及链路追踪ID（requestId）。
 * 行为：通过静态工厂方法 ok() / error() 快速构建响应，构造时自动从 MDC 获取 REQUEST_ID_HEADER 填充 requestId。
 * 使用：所有 Controller 返回 R 对象，配合 WrapperResponseBodyAdvice 对非 R 类型自动包装。
 * 注意：依赖 RequestIdFilter 提前将 requestId 注入 MDC；无参构造供序列化框架（如 Fastjson2）使用。
 */
@Data
@Schema(description = "通用响应结果")
public class R<T> {

    @Schema(description = "业务状态码，200-成功，其它-失败", example = "200")
    private int code;

    @Schema(description = "响应消息", example = "OK")
    private String msg;

    @Schema(description = "响应数据")
    private T data;

    @Schema(description = "请求id", example = "1af123c11412e")
    private String requestId;

    /**
     * 构建表示请求成功的统一响应。
     *
     * @return 操作结果
     */
    public static R<Void> ok() {
        return new R<>(SUCCESS, OK, null);
    }

    /**
     * 构建表示请求成功的统一响应。
     *
     * @param data 要封装的业务数据
     * @param <T> 参与转换或查询的数据类型
     * @return 封装后的本次操作返回的业务值
     */
    public static <T> R<T> ok(T data) {
        return new R<>(SUCCESS, OK, data);
    }

    /**
     * 构建携带业务错误信息的统一响应。
     *
     * @param msg 响应或异常携带的说明文案
     * @param <T> 参与转换或查询的数据类型
     * @return 封装后的本次操作返回的业务值
     */
    public static <T> R<T> error(String msg) {
        return new R<>(FAILED, msg, null);
    }

    /**
     * 构建携带业务错误信息的统一响应。
     *
     * @param code 业务编码
     * @param msg 响应或异常携带的说明文案
     * @param <T> 参与转换或查询的数据类型
     * @return 封装后的本次操作返回的业务值
     */
    public static <T> R<T> error(int code, String msg) {
        return new R<>(code, msg, null);
    }

    /**
     * 创建用于封装接口业务响应的结果。
     */
    public R() {
    }

    /**
     * 创建用于封装接口业务响应的结果。
     *
     * @param code 业务编码
     * @param msg 响应或异常携带的说明文案
     * @param data 要封装的业务数据
     */
    public R(int code, String msg, T data) {
        this.code = code;
        this.msg = msg;
        this.data = data;
        this.requestId = MDC.get(Constant.REQUEST_ID_HEADER);
    }

    /**
     * 判断响应中的业务状态是否为成功。
     *
     * @return 业务状态码表示成功时为 {@code true}
     */
    public boolean success() {
        return code == SUCCESS;
    }

    /**
     * 为当前响应记录用于日志追踪的请求 ID。
     *
     * @param requestId 用于关联日志的请求标识
     * @return 附加请求 ID 后的当前响应对象
     */
    public R<T> requestId(String requestId) {
        this.requestId = requestId;
        return this;
    }
}
