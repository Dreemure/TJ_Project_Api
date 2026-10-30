package com.tjxt.tjremark.Service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.tjxt.tjcommon.Model.Dto.PageDTO;
import com.tjxt.tjremark.Entity.CollectRecord;
import com.tjxt.tjremark.Model.Dto.CollectFormDTO;
import com.tjxt.tjremark.Model.Query.CollectPageQuery;
import com.tjxt.tjremark.Model.Vo.CollectVO;

import java.util.List;
import java.util.Set;

/**
 * <p>
 * 收藏记录表 服务类
 * </p>
 *
 * <p>与 {@link ILikedRecordService} 一一对称：写（收藏/取消）、读"我收藏了哪些"、
 * 读"我的收藏分页"。区别只有两点，且都是业务差异而不是写法差异：</p>
 * <ul>
 *   <li>收藏是**强一致**的诉求（用户点开"我的收藏"必须看到刚收藏的课程），
 *       所以直接落库，不像点赞那样走 Redis + 定时任务聚合；</li>
 *   <li>收藏列表要展示标题与封面，需要跨服务查课程（gRPC），点赞不需要。</li>
 * </ul>
 *
 * <p><b>为什么 extends {@code IService<CollectRecord>}</b>：与点赞一致，便于实现类直接复用
 * MyBatis-Plus 的 {@code lambdaQuery()/save()/remove()}。注意包名是
 * {@code com.baomidou.mybatisplus.spring.service.IService}（spring-boot4 starter 的新包），
 * **不是**老项目的 {@code com.baomidou.mybatisplus.extension.service.IService}。</p>
 *
 * @author 虎哥
 */
public interface ICollectRecordService extends IService<CollectRecord> {

    /**
     * 收藏或取消收藏。
     *
     * <p>一个方法同时承担两个动作，用 {@code collected} 区分 —— 与
     * {@link ILikedRecordService#addLikeRecord} 完全对称，前端也按这个契约对接。</p>
     *
     * <p>幂等语义：重复收藏（已存在）与重复取消（不存在）都不报错、不产生副作用。</p>
     *
     * @param collectDTO 收藏表单（bizId / bizType / collected）
     */
    void addCollectRecord(CollectFormDTO collectDTO);

    /**
     * 批量查询：给定业务id中，当前登录用户收藏过的那些。
     *
     * <p>用途是列表页回显收藏状态（"这个课程我收藏过吗"），所以只返回 bizId 集合。</p>
     *
     * <p><b>身份从 {@code UserContext.getUser()} 取，不从参数传</b>：与点赞同理 ——
     * 传 userId 就等于允许查询别人的收藏状态。取不到用户或入参为空时返回空集合而不是抛错：
     * 调用方只是用来回显一个图标，未登录/上下文丢失时降级为"都没收藏"是合理的。</p>
     *
     * @param bizIds 待判断的业务id列表
     * @return 当前用户已收藏的业务id集合；未登录或入参为空时返回空集合
     */
    Set<Long> isBizCollected(List<Long> bizIds);

    /**
     * 我的收藏分页。
     *
     * <p>只查当前登录用户的收藏，按收藏时间倒序（走 {@code idx_user_create}）。</p>
     *
     * @param query 分页条件（pageNo / pageSize / bizType）
     * @return 收藏分页结果；未登录时返回空分页而不是抛错
     */
    PageDTO<CollectVO> queryMyCollectPage(CollectPageQuery query);
}
