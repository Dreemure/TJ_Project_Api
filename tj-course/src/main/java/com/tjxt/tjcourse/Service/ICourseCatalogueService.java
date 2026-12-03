package com.tjxt.tjcourse.Service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.tjxt.tjcourse.Entity.CourseCatalogue;
import com.tjxt.tjcourse.Model.Vo.CataSimpleInfoVO;
import com.tjxt.tjcourse.Model.Vo.CataVO;
import com.tjxt.tjmicroservice.Model.Dto.Course.CatalogueDTO;
import com.tjxt.tjmicroservice.Model.Dto.Course.MediaQuoteDTO;
import com.tjxt.tjmicroservice.Model.Dto.Course.SectionInfoDTO;

import java.util.List;

/**
 * <p>
 * 目录草稿 服务类
 * </p>
 */
public interface ICourseCatalogueService extends IService<CourseCatalogue> {

    /**
     * 查询线上课程目录
     *
     * @param courseId 课程id
     * @return 课程目录
     * @param withPractice 是否附带目录中的练习题
     */
    List<CatalogueDTO> queryCourseCatalogues(Long courseId, Boolean withPractice);

    /**
     * 批量统计媒资id引用次数
     *
     * @param mediaIds 媒资id
     * @return 媒资引用次数
     */
    List<MediaQuoteDTO> countMediaUserInfo(List<Long> mediaIds);

    /**
     * 获取简单的小节信息，
     *
     * @param sectionId 小节id
     * @return 课程id，媒资id，是否支持免费试看，免费试看时长
     */
    SectionInfoDTO getSimpleSectionInfo(Long sectionId);

    /**
     * 根据课程id获取课程的目录列表
     *
     * @param courseId 课程id
     * @return 课程的目录列表
     */
    List<CataSimpleInfoVO> getCatasIndexList(Long courseId);

    /**
     * 按目录 ID 批量读取简要信息。
     *
     * @param ids 待处理的ID集合
     * @return 目录简要信息列表
     */
    List<CataSimpleInfoVO> getManyCataSimpleInfo(List<Long> ids);

    /**
     * 按指定 ID查询小节信息。
     *
     * @param id 课程目录 ID
     * @return 目录简要信息
     */
    CataSimpleInfoVO querySectionInfoById(Long id);

    /**
     * 读取用于页面展示的课程教学目录。
     *
     * @param courseId 课程ID
     * @param withPractice 是否附带目录中的练习题
     * @return 目录列表
     */
    List<CataVO> queryCourseCataloguesVO(Long courseId, Boolean withPractice);
}

