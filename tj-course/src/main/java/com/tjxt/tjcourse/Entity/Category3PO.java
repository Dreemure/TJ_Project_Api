package com.tjxt.tjcourse.Entity;

import lombok.Data;
import java.util.List;

/**
 * 承载查询得到的三级课程分类数据。
 */
@Data
public class Category3PO {

    private Long firstCateId;
    private Long secondCateId;
    private Long thirdCateId;

    /**
     * 设置category3ID。
     *
     * @param categoryIdList 传入的分类 ID列表
     */
    public void setId(List<Long> categoryIdList) {
        if(firstCateId != null) {
            categoryIdList.add(firstCateId);
        }
        if (secondCateId != null) {
            categoryIdList.add(secondCateId);
        }
        if(thirdCateId != null) {
            categoryIdList.add(thirdCateId);
        }
    }
}
