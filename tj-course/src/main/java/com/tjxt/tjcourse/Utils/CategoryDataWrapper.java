package com.tjxt.tjcourse.Utils;

import com.tjxt.tjcommon.Utils.TreeDataUtils;
import com.tjxt.tjcourse.Entity.Category;
import com.tjxt.tjcourse.Model.Vo.SimpleCategoryVO;

import java.util.List;

/**
 * 承载课程分类读取过程中使用的数据。
 */
public class CategoryDataWrapper implements TreeDataUtils.DataProcessor<SimpleCategoryVO, Category> {

    @Override
    public Object getParentKey(Category category) {
        return category.getParentId();
    }

    @Override
    public Object getKey(Category category) {
        return category.getId();
    }

    @Override
    public Object getRootKey() {
        return 0L;
    }

    @Override
    public List<SimpleCategoryVO> getChild(SimpleCategoryVO simpleCategoryVO) {
        return simpleCategoryVO.getChildren();
    }

    @Override
    public void setChild(SimpleCategoryVO parent, List<SimpleCategoryVO> child) {
        parent.setChildren(child);
    }
}
