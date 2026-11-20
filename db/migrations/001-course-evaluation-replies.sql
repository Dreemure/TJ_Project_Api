-- 保存课程评价下的回复。parent_id 为空时直接回复评价，否则指向同一评价下的另一条回复。
-- 课程服务校验父回复的归属。删除评价时由外键级联删除其全部回复。
CREATE TABLE IF NOT EXISTS tj_course.course_evaluation_reply (
    id BIGINT NOT NULL AUTO_INCREMENT,
    evaluation_id BIGINT NOT NULL,
    parent_id BIGINT,
    user_id BIGINT NOT NULL,
    content VARCHAR(512) NOT NULL,
    create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    -- 按评价筛选并按回复 ID 分页。
    KEY idx_evaluation_reply (evaluation_id, id),
    CONSTRAINT fk_reply_evaluation FOREIGN KEY (evaluation_id)
        REFERENCES tj_course.course_evaluation (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
