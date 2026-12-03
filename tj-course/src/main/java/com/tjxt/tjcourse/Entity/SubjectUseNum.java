package com.tjxt.tjcourse.Entity;

import lombok.*;

/**
 * 承载题目在业务中的引用次数。
 */
@Data
@EqualsAndHashCode
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class SubjectUseNum {
    private Long id;
    private Integer num;
}

