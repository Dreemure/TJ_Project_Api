package com.tjxt.tjcourse.Grpc;

import com.google.protobuf.Empty;
import com.google.protobuf.Timestamp;
import com.tjxt.tjcourse.Model.Dto.CourseSimpleInfoListDTO;
import com.tjxt.tjcourse.Model.Vo.CataSimpleInfoVO;
import com.tjxt.tjcourse.Model.Vo.CategoryVO;
import com.tjxt.tjcourse.Service.ICategoryService;
import com.tjxt.tjcourse.Service.ICourseCatalogueService;
import com.tjxt.tjcourse.Service.ICourseService;
import com.tjxt.tjmicroservice.Model.Dto.Course.CourseDTO;
import com.tjxt.tjmicroservice.Model.Dto.Course.CourseFullInfoDTO;
import com.tjxt.tjmicroservice.Model.Dto.Course.CourseSimpleInfoDTO;
import com.tjxt.tjmicroservice.Model.Dto.Course.MediaQuoteDTO;
import com.tjxt.tjmicroservice.Model.Dto.Course.SectionInfoDTO;
import com.tjxt.tjmicroservice.Model.Dto.Course.SubNumAndCourseNumDTO;
import com.tjxt.tjmicroservice.proto.BatchQueryCatalogueRequest;
import com.tjxt.tjmicroservice.proto.CataSimpleInfoList;
import com.tjxt.tjmicroservice.proto.CategoryBasicResponse;
import com.tjxt.tjmicroservice.proto.CourseServiceGrpc;
import com.tjxt.tjmicroservice.proto.CourseSimpleInfoList;
import com.tjxt.tjmicroservice.proto.GetCourseInfoByIdRequest;
import com.tjxt.tjmicroservice.proto.GetSearchInfoRequest;
import com.tjxt.tjmicroservice.proto.GetSimpleInfoListRequest;
import com.tjxt.tjmicroservice.proto.InfoByTeacherIdsRequest;
import com.tjxt.tjmicroservice.proto.MediaQuoteList;
import com.tjxt.tjmicroservice.proto.MediaUserInfoRequest;
import com.tjxt.tjmicroservice.proto.SectionInfoRequest;
import com.tjxt.tjmicroservice.proto.SubNumAndCourseNumList;
import io.grpc.Status;
import io.grpc.stub.StreamObserver;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

/**
 * 课程 gRPC 入口，复用业务层并转换 DTO。
 * <p>空集合按业务契约短路，时间转换与客户端保持相同时区；题目查询归考试服务。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CourseGrpcService extends CourseServiceGrpc.CourseServiceImplBase {

    private final ICourseService courseService;

    private final ICourseCatalogueService courseCatalogueService;

    private final ICategoryService categoryService;

    /**
     * 根据目录id列表批量查询目录信息（供笔记、评论等场景回显"第几章第几节"）
     *
     * @param request 批量查询目录的请求参数
     * @param responseObserver 用于发送结果或错误并结束RPC的观察者
     */
    @Override
    public void batchQueryCatalogue(BatchQueryCatalogueRequest request,
                                    StreamObserver<CataSimpleInfoList> responseObserver) {
        List<Long> ids = request.getIdsList();
        try {
            // 业务侧对空 id 列表已经短路返回空集合，这里无需额外判空
            List<CataSimpleInfoVO> catas = courseCatalogueService.getManyCataSimpleInfo(ids);
            CataSimpleInfoList.Builder builder = CataSimpleInfoList.newBuilder();
            if (catas != null) {
                for (CataSimpleInfoVO cata : catas) {
                    builder.addCataSimpleInfos(toProtoCataSimpleInfo(cata));
                }
            }
            responseObserver.onNext(builder.build());
            responseObserver.onCompleted();
        } catch (Exception e) {
            onError(responseObserver, "batchQueryCatalogue", ids, e);
        }
    }

    /**
     * 获取全部分类的基础信息（id、名称、父id），SDK 的 CategoryCache 靠它缓存分类树
     *
     * @param request 空的请求参数
     * @param responseObserver 用于发送结果或错误并结束RPC的观察者
     */
    @Override
    public void getAllOfOneLevel(Empty request,
                                 StreamObserver<CategoryBasicResponse> responseObserver) {
        try {
            List<CategoryVO> categories = categoryService.allOfOneLevel();
            CategoryBasicResponse.Builder builder = CategoryBasicResponse.newBuilder();
            if (categories != null) {
                for (CategoryVO category : categories) {
                    builder.addCategories(toProtoCategory(category));
                }
            }
            responseObserver.onNext(builder.build());
            responseObserver.onCompleted();
        } catch (Exception e) {
            onError(responseObserver, "getAllOfOneLevel", null, e);
        }
    }

    /**
     * 根据老师id列表统计其负责的课程数与出题数
     *
     * @param request 信息by教师ID列表的请求参数
     * @param responseObserver 用于发送结果或错误并结束RPC的观察者
     */
    @Override
    public void infoByTeacherIds(InfoByTeacherIdsRequest request,
                                 StreamObserver<SubNumAndCourseNumList> responseObserver) {
        List<Long> teacherIds = request.getTeacherIdsList();
        try {
            // 课程数的统计 SQL 用 <foreach> 拼 in (...)，空列表会拼出非法的 in () 导致 SQL 异常，
            // 因此在这里短路（CourseInfoController#infoByTeacherIds 也是这么处理的）
            if (teacherIds.isEmpty()) {
                responseObserver.onNext(SubNumAndCourseNumList.getDefaultInstance());
                responseObserver.onCompleted();
                return;
            }
            List<SubNumAndCourseNumDTO> list = courseService.countSubjectNumAndCourseNumOfTeacher(teacherIds);
            SubNumAndCourseNumList.Builder builder = SubNumAndCourseNumList.newBuilder();
            if (list != null) {
                for (SubNumAndCourseNumDTO dto : list) {
                    builder.addSubNumAndCourse(toProtoSubNumAndCourseNum(dto));
                }
            }
            responseObserver.onNext(builder.build());
            responseObserver.onCompleted();
        } catch (Exception e) {
            onError(responseObserver, "infoByTeacherIds", teacherIds, e);
        }
    }

    /**
     * 根据小节id获取小节对应的课程id、媒资id与免费试看信息
     *
     * @param request 小节信息的请求参数
     * @param responseObserver 用于发送结果或错误并结束RPC的观察者
     */
    @Override
    public void sectionInfo(SectionInfoRequest request,
                            StreamObserver<com.tjxt.tjmicroservice.proto.SectionInfoDTO> responseObserver) {
        Long sectionId = request.getSectionId();
        try {
            // 不是小节（章/练习）或查不到时，业务侧返回字段全空的 DTO，这里原样转成默认值响应
            SectionInfoDTO dto = courseCatalogueService.getSimpleSectionInfo(sectionId);
            responseObserver.onNext(toProtoSectionInfo(dto));
            responseObserver.onCompleted();
        } catch (Exception e) {
            onError(responseObserver, "sectionInfo", sectionId, e);
        }
    }

    /**
     * 根据媒资id列表统计每个媒资被课程目录引用的次数（媒资服务删文件前的引用校验）
     *
     * @param request 媒资用户信息的请求参数
     * @param responseObserver 用于发送结果或错误并结束RPC的观察者
     */
    @Override
    public void mediaUserInfo(MediaUserInfoRequest request,
                              StreamObserver<MediaQuoteList> responseObserver) {
        List<Long> mediaIds = request.getMediaIdsList();
        try {
            // 业务侧对空列表返回空集合、对未被引用的媒资补 0，这里只做转换
            List<MediaQuoteDTO> list = courseCatalogueService.countMediaUserInfo(mediaIds);
            MediaQuoteList.Builder builder = MediaQuoteList.newBuilder();
            if (list != null) {
                for (MediaQuoteDTO dto : list) {
                    builder.addMediaQuotes(toProtoMediaQuote(dto));
                }
            }
            responseObserver.onNext(builder.build());
            responseObserver.onCompleted();
        } catch (Exception e) {
            onError(responseObserver, "mediaUserInfo", mediaIds, e);
        }
    }

    /**
     * 根据课程id查询上架入索引库所需的课程信息
     *
     * @param request get搜索信息的请求参数
     * @param responseObserver 用于发送结果或错误并结束RPC的观察者
     */
    @Override
    public void getSearchInfo(GetSearchInfoRequest request,
                              StreamObserver<com.tjxt.tjmicroservice.proto.CourseSearchDTO> responseObserver) {
        Long id = request.getId();
        try {
            // 业务侧的 CourseDTO 与 proto 的 CourseSearchDTO 字段口径一致，
            // 与 HTTP 入口 CourseInfoController#getSearchInfo 走的是同一个业务方法
            CourseDTO dto = courseService.getCourseDTOById(id);
            responseObserver.onNext(toProtoCourseSearch(dto));
            responseObserver.onCompleted();
        } catch (Exception e) {
            onError(responseObserver, "getSearchInfo", id, e);
        }
    }

    /**
     * 根据课程id获取课程基本信息，可选带出目录与教师数据（学习服务判断课程有效性时用）
     *
     * @param request get课程信息byID的请求参数
     * @param responseObserver 用于发送结果或错误并结束RPC的观察者
     */
    @Override
    public void getCourseInfoById(GetCourseInfoByIdRequest request,
                                  StreamObserver<com.tjxt.tjmicroservice.proto.CourseFullInfoDTO> responseObserver) {
        Long id = request.getId();
        boolean withCatalogue = request.getWithCatalogue();
        boolean withTeachers = request.getWithTeachers();
        try {
            CourseFullInfoDTO dto = courseService.getInfoById(id, withCatalogue, withTeachers);
            responseObserver.onNext(toProtoCourseFullInfo(dto));
            responseObserver.onCompleted();
        } catch (Exception e) {
            onError(responseObserver, "getCourseInfoById", id, e);
        }
    }

    /**
     * 根据课程id列表批量查询课程简要信息（学习服务、评论服务回显课程名/封面等）
     *
     * @param request get简要信息列表的请求参数
     * @param responseObserver 用于发送结果或错误并结束RPC的观察者
     */
    @Override
    public void getSimpleInfoList(GetSimpleInfoListRequest request,
                                  StreamObserver<CourseSimpleInfoList> responseObserver) {
        List<Long> ids = request.getIdsList();
        try {
            // 业务侧的 in 条件是"条件非空才拼接"，空 id 列表会让 where 整体失效、退化成全表查询，
            // 因此空参直接返回空列表，绝不把整张 course 表捞出来
            if (ids.isEmpty()) {
                responseObserver.onNext(CourseSimpleInfoList.getDefaultInstance());
                responseObserver.onCompleted();
                return;
            }
            CourseSimpleInfoListDTO query = new CourseSimpleInfoListDTO();
            query.setIds(ids);
            List<CourseSimpleInfoDTO> list = courseService.getSimpleInfoList(query);
            CourseSimpleInfoList.Builder builder = CourseSimpleInfoList.newBuilder();
            if (list != null) {
                for (CourseSimpleInfoDTO dto : list) {
                    builder.addCourses(toProtoCourseSimpleInfo(dto));
                }
            }
            responseObserver.onNext(builder.build());
            responseObserver.onCompleted();
        } catch (Exception e) {
            onError(responseObserver, "getSimpleInfoList", ids, e);
        }
    }

    // ==================== 业务 DTO → proto 转换 ====================

    /**
     * 目录简单信息 → proto。
     * <p>proto 的标量字段不接受 null，这里逐个兜底，避免拆箱 NPE。</p>
     */
    private com.tjxt.tjmicroservice.proto.CataSimpleInfoDTO toProtoCataSimpleInfo(CataSimpleInfoVO vo) {
        if (vo == null) {
            return com.tjxt.tjmicroservice.proto.CataSimpleInfoDTO.getDefaultInstance();
        }
        return com.tjxt.tjmicroservice.proto.CataSimpleInfoDTO.newBuilder()
                .setId(vo.getId() == null ? 0L : vo.getId())
                .setName(vo.getName() == null ? "" : vo.getName())
                .setCIndex(vo.getCIndex() == null ? 0 : vo.getCIndex())
                .build();
    }

    /** 分类信息 → proto（level 与 children 不在契约里，故不下发） */
    private com.tjxt.tjmicroservice.proto.CategoryBasicDTO toProtoCategory(CategoryVO vo) {
        if (vo == null) {
            return com.tjxt.tjmicroservice.proto.CategoryBasicDTO.getDefaultInstance();
        }
        return com.tjxt.tjmicroservice.proto.CategoryBasicDTO.newBuilder()
                .setId(vo.getId() == null ? 0L : vo.getId())
                .setName(vo.getName() == null ? "" : vo.getName())
                .setParentId(vo.getParentId() == null ? 0L : vo.getParentId())
                .build();
    }

    /** 老师出题/讲课统计 → proto */
    private com.tjxt.tjmicroservice.proto.SubNumAndCourseNumDTO toProtoSubNumAndCourseNum(
            SubNumAndCourseNumDTO dto) {
        if (dto == null) {
            return com.tjxt.tjmicroservice.proto.SubNumAndCourseNumDTO.getDefaultInstance();
        }
        return com.tjxt.tjmicroservice.proto.SubNumAndCourseNumDTO.newBuilder()
                .setTeacherId(dto.getTeacherId() == null ? 0L : dto.getTeacherId())
                .setCourseNum(dto.getCourseNum() == null ? 0 : dto.getCourseNum())
                .setSubjectNum(dto.getSubjectNum() == null ? 0 : dto.getSubjectNum())
                .build();
    }

    /**
     * 小节信息 → proto。
     * <p>业务侧查不到时返回的是字段全 null 的 DTO（不是 null），所以这里的兜底不能省：
     * 它既兜 null 对象，也兜对象里的 null 字段。</p>
     */
    private com.tjxt.tjmicroservice.proto.SectionInfoDTO toProtoSectionInfo(SectionInfoDTO dto) {
        if (dto == null) {
            return com.tjxt.tjmicroservice.proto.SectionInfoDTO.getDefaultInstance();
        }
        return com.tjxt.tjmicroservice.proto.SectionInfoDTO.newBuilder()
                .setCourseId(dto.getCourseId() == null ? 0L : dto.getCourseId())
                .setMediaId(dto.getMediaId() == null ? 0L : dto.getMediaId())
                .setTrailer(Boolean.TRUE.equals(dto.getTrailer()))
                .setFreeDuration(dto.getFreeDuration() == null ? 0 : dto.getFreeDuration())
                .build();
    }

    /** 媒资引用次数 → proto */
    private com.tjxt.tjmicroservice.proto.MediaQuoteDTO toProtoMediaQuote(MediaQuoteDTO dto) {
        if (dto == null) {
            return com.tjxt.tjmicroservice.proto.MediaQuoteDTO.getDefaultInstance();
        }
        return com.tjxt.tjmicroservice.proto.MediaQuoteDTO.newBuilder()
                .setMediaId(dto.getMediaId() == null ? 0L : dto.getMediaId())
                .setQuoteNum(dto.getQuoteNum() == null ? 0 : dto.getQuoteNum())
                .build();
    }

    /**
     * 课程信息（业务 CourseDTO）→ 索引库用的 proto CourseSearchDTO。
     * <p>索引根据课程状态和软删除标记筛选公开课程。</p>
     */
    private com.tjxt.tjmicroservice.proto.CourseSearchDTO toProtoCourseSearch(CourseDTO dto) {
        if (dto == null) {
            return com.tjxt.tjmicroservice.proto.CourseSearchDTO.getDefaultInstance();
        }
        return com.tjxt.tjmicroservice.proto.CourseSearchDTO.newBuilder()
                .setId(dto.getId() == null ? 0L : dto.getId())
                .setName(dto.getName() == null ? "" : dto.getName())
                .setCategoryIdLv1(dto.getCategoryIdLv1() == null ? 0L : dto.getCategoryIdLv1())
                .setCategoryIdLv2(dto.getCategoryIdLv2() == null ? 0L : dto.getCategoryIdLv2())
                .setCategoryIdLv3(dto.getCategoryIdLv3() == null ? 0L : dto.getCategoryIdLv3())
                .setCoverUrl(dto.getCoverUrl() == null ? "" : dto.getCoverUrl())
                .setPrice(dto.getPrice() == null ? 0 : dto.getPrice())
                .setFree(Boolean.TRUE.equals(dto.getFree()))
                .setPublishTime(toTimestamp(dto.getPublishTime()))
                .setSections(dto.getSections() == null ? 0 : dto.getSections())
                .setDuration(dto.getDuration() == null ? 0 : dto.getDuration())
                .setTeacher(dto.getTeacher() == null ? 0L : dto.getTeacher())
                .setCourseType(dto.getCourseType() == null ? 0 : dto.getCourseType())
                .setSold(dto.getSold() == null ? 0 : dto.getSold())
                .setScore(dto.getScore() == null ? 0 : dto.getScore())
                .setStatus(dto.getStatus() == null ? 0 : dto.getStatus())
                .setDeleted(dto.getDeleted() == null ? 0 : dto.getDeleted())
                .build();
    }

    /**
     * 课程完整信息 → proto。
     *
     * <p>注意：proto 的 CourseFullInfoDTO 里没有目录字段，业务侧 {@code chapters} 无法下发
     * （客户端的转换方法也因此留有"chapters 需补充"的注释），{@code withCatalogue} 只影响业务侧查询。</p>
     */
    private com.tjxt.tjmicroservice.proto.CourseFullInfoDTO toProtoCourseFullInfo(CourseFullInfoDTO dto) {
        if (dto == null) {
            return com.tjxt.tjmicroservice.proto.CourseFullInfoDTO.getDefaultInstance();
        }
        var builder = com.tjxt.tjmicroservice.proto.CourseFullInfoDTO.newBuilder()
                .setId(dto.getId() == null ? 0L : dto.getId())
                .setName(dto.getName() == null ? "" : dto.getName())
                .setCoverUrl(dto.getCoverUrl() == null ? "" : dto.getCoverUrl())
                .setPrice(dto.getPrice() == null ? 0 : dto.getPrice())
                .setFirstCateId(dto.getFirstCateId() == null ? 0L : dto.getFirstCateId())
                .setSecondCateId(dto.getSecondCateId() == null ? 0L : dto.getSecondCateId())
                .setThirdCateId(dto.getThirdCateId() == null ? 0L : dto.getThirdCateId())
                .setSectionNum(dto.getSectionNum() == null ? 0 : dto.getSectionNum())
                .setPurchaseEndTime(toTimestamp(dto.getPurchaseEndTime()))
                .setValidDuration(dto.getValidDuration() == null ? 0 : dto.getValidDuration());
        // withTeachers=false 时业务侧不给 teacherIds（null），addAll 传 null 会 NPE，必须判空
        if (dto.getTeacherIds() != null) {
            builder.addAllTeacherIds(dto.getTeacherIds());
        }
        return builder.build();
    }

    /** 课程简要信息 → proto */
    private com.tjxt.tjmicroservice.proto.CourseSimpleInfoDTO toProtoCourseSimpleInfo(CourseSimpleInfoDTO dto) {
        if (dto == null) {
            return com.tjxt.tjmicroservice.proto.CourseSimpleInfoDTO.getDefaultInstance();
        }
        return com.tjxt.tjmicroservice.proto.CourseSimpleInfoDTO.newBuilder()
                .setId(dto.getId() == null ? 0L : dto.getId())
                .setName(dto.getName() == null ? "" : dto.getName())
                .setCoverUrl(dto.getCoverUrl() == null ? "" : dto.getCoverUrl())
                .setPrice(dto.getPrice() == null ? 0 : dto.getPrice())
                .setStatus(dto.getStatus() == null ? 0 : dto.getStatus())
                .setFree(Boolean.TRUE.equals(dto.getFree()))
                .setFirstCateId(dto.getFirstCateId() == null ? 0L : dto.getFirstCateId())
                .setSecondCateId(dto.getSecondCateId() == null ? 0L : dto.getSecondCateId())
                .setThirdCateId(dto.getThirdCateId() == null ? 0L : dto.getThirdCateId())
                .setSectionNum(dto.getSectionNum() == null ? 0 : dto.getSectionNum())
                .setPurchaseEndTime(toTimestamp(dto.getPurchaseEndTime()))
                .setValidDuration(dto.getValidDuration() == null ? 0 : dto.getValidDuration())
                .build();
    }

    /**
     * 业务 LocalDateTime → proto Timestamp。
     *
     * <p>为什么用系统默认时区：客户端的 {@code convertTimestamp} 也是按 {@code ZoneId.systemDefault()}
     * 反解时间戳的，服务端用同一口径才能保证"业务时间 → proto → 业务时间"不变形；
     * null 时间按 proto 惯例落成默认时间戳（秒/纳秒都为 0），客户端会把它还原成 null。</p>
     */
    private Timestamp toTimestamp(LocalDateTime time) {
        if (time == null) {
            return Timestamp.getDefaultInstance();
        }
        Instant instant = time.atZone(ZoneId.systemDefault()).toInstant();
        return Timestamp.newBuilder()
                .setSeconds(instant.getEpochSecond())
                .setNanos(instant.getNano())
                .build();
    }

    /**
     * 统一的失败处理：记录日志并把异常转成 gRPC 的 INTERNAL 状态返回。
     */
    private void onError(StreamObserver<?> responseObserver, String method, Object param, Exception e) {
        log.error("gRPC 服务端处理失败：{}, param={}", method, param, e);
        responseObserver.onError(Status.INTERNAL
                .withDescription(method + " 处理失败：" + e.getMessage())
                .withCause(e)
                .asRuntimeException());
    }
}
