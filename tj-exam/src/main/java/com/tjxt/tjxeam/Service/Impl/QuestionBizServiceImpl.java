package com.tjxt.tjxeam.Service.Impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.tjxt.tjcommon.Utils.BeanUtils;
import com.tjxt.tjcommon.Utils.CollUtils;
import com.tjxt.tjmicroservice.Model.Dto.Exam.QuestionBizDTO;
import com.tjxt.tjmicroservice.Model.Dto.IdAndNumDTO;
import com.tjxt.tjxeam.Entity.QuestionBiz;
import com.tjxt.tjxeam.Mapper.QuestionBizMapper;
import com.tjxt.tjxeam.Service.IQuestionBizService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * <p>
 * 问题和业务关联表，例如把小节id和问题id关联，一个小节下可以有多个问题 服务实现类
 * </p>
 */
@Service
public class QuestionBizServiceImpl extends ServiceImpl<QuestionBizMapper, QuestionBiz> implements IQuestionBizService {

    @Override
    public int countUsedTimes(Long questionId) {
        return Math.toIntExact(lambdaQuery()
                .eq(QuestionBiz::getQuestionId, questionId)
                .count());

    }

    @Override
    public Map<Long, Integer> countUsedTimes(Set<Long> qIds) {
        if (CollUtils.isEmpty(qIds)) {
            return CollUtils.emptyMap();
        }
        return IdAndNumDTO.toMap(baseMapper.countUsedTimes(qIds));
    }

    @Override
    public List<QuestionBizDTO> queryQuestionIdsByBizId(Long bizId) {
        List<QuestionBiz> list = lambdaQuery()
                .eq(QuestionBiz::getBizId, bizId)
                .list();
        return BeanUtils.copyList(list, QuestionBizDTO.class);
    }

    @Override
    public List<QuestionBizDTO> queryQuestionIdsByBizIds(List<Long> bizIds) {
        if (CollUtils.isEmpty(bizIds)) {
            return CollUtils.emptyList();
        }
        List<QuestionBiz> list = lambdaQuery()
                .in(QuestionBiz::getBizId, bizIds)
                .list();
        return BeanUtils.copyList(list, QuestionBizDTO.class);
    }

    @Override
    @Transactional // @Transactional 是 Spring 提供的声明式事务注解，用来简化数据库事务管理。加在类或方法上后，Spring 会通过 AOP 代理自动开启、提交或回滚事务
    public void saveQuestionBizInfoBatch(List<QuestionBizDTO> qbs) {
        if (CollUtils.isEmpty(qbs)) {
            return;
        }
        // 1.获取业务id
        Set<Long> bizIds = qbs.stream().map(QuestionBizDTO::getBizId).collect(Collectors.toSet());
        // 2.删除旧数据
        remove(new LambdaQueryWrapper<QuestionBiz>().in(QuestionBiz::getBizId, bizIds));
        // 3.插入新数据
        List<QuestionBiz> list = qbs.stream()
                .map(q -> QuestionBiz.of(null, q.getBizId(), q.getQuestionId()))
                .collect(Collectors.toList());
        saveBatch(list);
    }

    @Override
    public Map<Long, Integer> queryQuestionScoresByBizIds(Iterable<Long> bizIds) {
        if (CollUtils.isEmpty(bizIds)) {
            return CollUtils.emptyMap();
        }
        // 1.统计biz及对应题目的分数和
        List<IdAndNumDTO> list = baseMapper.countQuestionScoresByBizIds(bizIds);
        // 2.数据处理
        return IdAndNumDTO.toMap(list);
    }

}
