CREATE TABLE IF NOT EXISTS tj_course.course_evaluation_reply (
    id BIGINT NOT NULL AUTO_INCREMENT,
    evaluation_id BIGINT NOT NULL,
    parent_id BIGINT,
    user_id BIGINT NOT NULL,
    content VARCHAR(512) NOT NULL,
    create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_evaluation_reply (evaluation_id, id),
    CONSTRAINT fk_reply_evaluation FOREIGN KEY (evaluation_id)
        REFERENCES tj_course.course_evaluation (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
