package com.tjxt.tjcourse.Utils;

import com.tjxt.tjcommon.Utils.TreeDataUtils;
import com.tjxt.tjcourse.Entity.Category;
import com.tjxt.tjcourse.Model.Vo.CategoryVO;

import java.util.List;

/**
 * 承载课程分类汇总使用的数据。
 */
public class CategoryDataWrapper2 implements TreeDataUtils.DataProcessor<CategoryVO, Category> {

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
    public List<CategoryVO> getChild(CategoryVO categoryVO) {
        return categoryVO.getChildren();
    }

    @Override
    public void setChild(CategoryVO parent, List<CategoryVO> child) {
        parent.setChildren(child);
    }

}
