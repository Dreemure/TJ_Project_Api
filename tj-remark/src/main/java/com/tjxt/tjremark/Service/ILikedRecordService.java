package com.tjxt.tjremark.Service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.tjxt.tjremark.Entity.LikedRecord;
import com.tjxt.tjremark.Model.Dto.LikeRecordFormDTO;

import java.util.List;
import java.util.Set;

/**
 * <p>
 * 点赞记录表 服务类
 * </p>
 *
 * <p>三个方法对应三条链路，缺一不可：</p>
 * <ul>
 *   <li>{@link #addLikeRecord}：写点赞（HTTP，来自 {@code /v2/likes}）；</li>
 *   <li>{@link #isBizLiked}：读"我点过哪些"（HTTP 列表接口 + gRPC {@code RemarkService.IsBizLiked}）；</li>
 *   <li>{@link #readLikedTimesAndSendMessage}：把点赞数变化通知业务方（PowerJob 定时任务调用）。</li>
 * </ul>
 *
 * <p><b>为什么接口 extends {@code IService<LikedRecord>}</b>：与老项目一致，
 * 便于实现类直接复用 MyBatis-Plus 的 {@code lambdaQuery()/save()/remove()}。
 * 注意包名是 {@code com.baomidou.mybatisplus.spring.service.IService}（spring-boot4 starter 的新包），
 * <b>不是</b>老项目的 {@code com.baomidou.mybatisplus.extension.service.IService} ——
 * 后者在新项目里不存在，照抄老代码的 import 会编译不过。与 tj-user 的用法一致。</p>
 *
 * @author 虎哥
 */
public interface ILikedRecordService extends IService<LikedRecord> {

    /**
     * 点赞或取消点赞。
     *
     * @param recordDTO 点赞表单（bizId / bizType / liked）
     */
    void addLikeRecord(LikeRecordFormDTO recordDTO);

    /**
     * 批量查询：给定业务id中，当前登录用户点过赞的那些。
     *
     * <p><b>用户身份从上下文取，不从参数传</b>：这是本服务同时被 HTTP（网关透传的
     * {@code user-info} 头，由 {@code UserContextFilter} 解析）与 gRPC（{@code UserRelayServerInterceptor}
     * 解析 Metadata）两条链路调用的关键 —— 两条链路都会把 userId 写进 tj-common 的
     * {@code UserContext}，因此这里统一用 {@code UserContext.getUser()} 就够了，
     * 路由到哪种实现都不用改。</p>
     *
     * <p><b>取不到用户时返回空集合而不是抛错</b>：调用方（如 tj-learning 的回答列表）
     * 只是用点赞状态回显一个图标，未登录/上下文丢失时降级为"都没点赞"是合理的；
     * 抛异常会让整条商品/回答列表查询失败，代价远大于收益。</p>
     *
     * @param bizIds 待判断的业务id列表
     * @return 当前用户已点赞的业务id集合；未登录或入参为空时返回空集合
     */
    Set<Long> isBizLiked(List<Long> bizIds);

    /**
     * 读取某一业务类型的点赞数增量并发送 MQ 通知业务方。
     *
     * @param bizType    业务类型（"QA" / "NOTE"）
     * @param maxBizSize 单次最多处理多少个业务对象（防止一轮任务数据量过大）
     */
    void readLikedTimesAndSendMessage(String bizType, int maxBizSize);
}
