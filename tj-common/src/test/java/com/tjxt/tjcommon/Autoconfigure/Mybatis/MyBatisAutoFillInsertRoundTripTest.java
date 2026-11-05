package com.tjxt.tjcommon.Autoconfigure.Mybatis;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.MybatisSqlSessionFactoryBuilder;
import com.baomidou.mybatisplus.core.config.GlobalConfig;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.TableInfo;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.core.toolkit.GlobalConfigUtils;
import com.tjxt.tjcommon.Utils.UserContext;
import org.apache.ibatis.exceptions.PersistenceException;
import org.apache.ibatis.executor.Executor;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.mapping.MappedStatement;
import org.apache.ibatis.plugin.Interceptor;
import org.apache.ibatis.plugin.Intercepts;
import org.apache.ibatis.plugin.Invocation;
import org.apache.ibatis.plugin.Signature;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.SQLIntegrityConstraintViolationException;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 使用 H2 与真实 SqlSession 验证审计字段 INSERT 往返。
 * <p>覆盖缺少 fill 注解、正常填充、用户上下文缺失及时间字段未声明填充的情况。
 * <p>实体内存值与实际 SQL、落库值分别断言，防止只填对象却未写入数据库。
 */
class MyBatisAutoFillInsertRoundTripTest {

    /** 当前登录用户 id。刻意取一个不会与自增主键混淆的值，避免"看起来相等"的假通过。 */
    private static final long USER_ID = 1001L;

    /**
     * H2 内存库。{@code MODE=MySQL} 贴近 MySQL 语法；{@code DATABASE_TO_LOWER=TRUE} 让未加引号的
     * 标识符统一小写（避免大小写敏感带来的假失败）；{@code DB_CLOSE_DELAY=-1} 保证最后一个连接
     * 关掉后内存库不被销毁。
     */
    private static final String JDBC_URL =
            "jdbc:h2:mem:tj_autofill_roundtrip;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1";

    /**
     * 镜像 db/schema.sql 里 course/course_content/course_teacher/subject/order/... 那一档：
     * {@code creater/updater} 是 {@code bigint NOT NULL} 且<b>没有 DEFAULT</b>。
     * 表名故意和生产表名无关：这是测试自建的表，不碰生产 DDL，也不受 schema.sql 变更影响。
     */
    private static final String DDL_NO_FILL = """
            CREATE TABLE autofill_no_fill (
                id          BIGINT NOT NULL AUTO_INCREMENT,
                name        VARCHAR(64),
                creater     BIGINT NOT NULL,
                create_time TIMESTAMP,
                updater     BIGINT NOT NULL,
                update_time TIMESTAMP,
                PRIMARY KEY (id)
            )
            """;

    /** 与上面完全同构的表，只给"带 fill 注解"的实体用；两张表分开便于对照。 */
    private static final String DDL_FILL = """
            CREATE TABLE autofill_fill (
                id          BIGINT NOT NULL AUTO_INCREMENT,
                name        VARCHAR(64),
                creater     BIGINT NOT NULL,
                create_time TIMESTAMP,
                updater     BIGINT NOT NULL,
                update_time TIMESTAMP,
                PRIMARY KEY (id)
            )
            """;

    /** 与 {@link #sqlSessionFactory} 同源，供测试自己执行 DDL/清理。 */
    private static JdbcDataSource dataSource;

    /** 手工搭的 MP 会话工厂：H2 DataSource + MybatisConfiguration + GlobalConfig（含填充器）。 */
    private static SqlSessionFactory sqlSessionFactory;

    /** 捕获真正下发给数据库的 SQL，用来把"列被省掉"从推断变成观测。 */
    private static SqlRecorder sqlRecorder;

    @BeforeAll
    static void buildMybatisPlusOverH2() {
        dataSource = new JdbcDataSource();
        dataSource.setURL(JDBC_URL);
        dataSource.setUser("sa");
        dataSource.setPassword("");

        MybatisConfiguration configuration = new MybatisConfiguration();
        configuration.setMapUnderscoreToCamelCase(true);
        configuration.setEnvironment(new Environment(
                "h2-autofill-roundtrip", new JdbcTransactionFactory(), dataSource));

        // 填充器的注册方式与生产等价：MybatisPlusConfig#metaObjectHandler() 是 Spring Bean，
        // 这里没有 Spring，就直接挂到 GlobalConfig 上（MP 从 Configuration 里取 MetaObjectHandler）。
        // 注意必须用 GlobalConfigUtils.defaults()：裸 new GlobalConfig() 的 dbConfig 是 null，
        // MP 注入 CRUD 时会 NPE（TableInfoHelper.initTableName 要读 dbConfig.getTablePrefix()）。
        GlobalConfig globalConfig = GlobalConfigUtils.defaults();
        globalConfig.setMetaObjectHandler(new MyBatisAutoFillHandler());
        GlobalConfigUtils.setGlobalConfig(configuration, globalConfig);

        sqlRecorder = new SqlRecorder();
        configuration.addInterceptor(sqlRecorder);

        configuration.addMapper(NoFillEntityMapper.class);
        configuration.addMapper(FillEntityMapper.class);

        sqlSessionFactory = new MybatisSqlSessionFactoryBuilder().build(configuration);
    }

    @BeforeEach
    void resetSchemaAndContext() throws SQLException {
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement()) {
            statement.execute("DROP TABLE IF EXISTS autofill_no_fill");
            statement.execute("DROP TABLE IF EXISTS autofill_fill");
            statement.execute(DDL_NO_FILL);
            statement.execute(DDL_FILL);
        }
        sqlRecorder.clear();
        // ThreadLocal 会在线程池里复用，残留会串味：每个用例开跑前先清空。
        UserContext.removeUser();
    }

    @AfterEach
    void clearUserContext() {
        UserContext.removeUser();
    }

    @Test
    @DisplayName("用例1（复现 bug）：实体没有 fill 注解 + NOT NULL 无默认值 → INSERT 被数据库拒绝，且 SQL 里根本没有 creater 列")
    void insertWithoutFillAnnotationMustBeRejectedByDatabase() {
        // 先把"门"钉住：没有 fill 注解时 MP 的填充标志就是 false，填充器一次都不会被调用。
        TableInfo tableInfo = TableInfoHelper.getTableInfo(NoFillEntity.class);
        assertNotNull(tableInfo, "Mapper 已经注册，TableInfo 必须已被 MP 初始化");
        assertFalse(tableInfo.isWithInsertFill(),
                "NoFillEntity 一个 fill 注解都没有，isWithInsertFill() 必须是 false"
                        + "（这正是修复前 29 个实体的状态：填充器不会被调用）");
        assertFalse(tableInfo.isWithUpdateFill(), "同理 isWithUpdateFill() 也必须是 false");

        UserContext.setUser(USER_ID);
        NoFillEntity entity = new NoFillEntity();
        entity.setName("修复前状态：无 fill 注解");

        try (SqlSession session = sqlSessionFactory.openSession(true)) {
            NoFillEntityMapper mapper = session.getMapper(NoFillEntityMapper.class);
            PersistenceException failure = assertThrows(PersistenceException.class,
                    () -> mapper.insert(entity),
                    "creater/updater 是 bigint NOT NULL 且没有 DEFAULT，而填充器没被调用"
                            + "（creater 仍是 null），MP 的 NOT_NULL 策略会把这两列从 INSERT 里省掉，"
                            + "数据库必须拒绝这条 INSERT——不拒绝就说明这条链路没被复现");
            assertNotNullConstraintViolation(failure, "creater");
        }

        // 直接观测：被拒绝的 INSERT 里压根没有 creater/updater 列（这是"省列"这句话的硬证据）。
        String sql = sqlRecorder.singleSql();
        String normalized = sql.toLowerCase(Locale.ROOT);
        System.out.println("[用例1] 被数据库拒绝的 SQL = " + sql);
        assertFalse(normalized.contains("creater"),
                "预期 creater 列被 MP 的 FieldStrategy.NOT_NULL 从 INSERT 里省掉，实际 SQL = " + sql);
        assertFalse(normalized.contains("updater"),
                "预期 updater 列被 MP 的 FieldStrategy.NOT_NULL 从 INSERT 里省掉，实际 SQL = " + sql);
    }

    @Test
    @DisplayName("用例2（证明修复）：带 fill 注解 + UserContext 有用户 → INSERT 成功，回查 creater/updater 等于该用户 id")
    void insertWithFillAnnotationMustSucceedAndPersistAuditColumns() {
        TableInfo tableInfo = TableInfoHelper.getTableInfo(FillEntity.class);
        assertNotNull(tableInfo, "Mapper 已经注册，TableInfo 必须已被 MP 初始化");
        assertTrue(tableInfo.isWithInsertFill(),
                "creater 带 @TableField(fill = FieldFill.INSERT)，isWithInsertFill() 必须是 true");
        assertTrue(tableInfo.isWithUpdateFill(),
                "updater 带 @TableField(fill = FieldFill.INSERT_UPDATE)，isWithUpdateFill() 必须是 true");

        UserContext.setUser(USER_ID);
        FillEntity entity = new FillEntity();
        entity.setName("修复后状态：带 fill 注解");
        // 故意不 setCreater/setUpdater：值只能来自填充器，避免"其实是我自己写的"这种假通过。

        try (SqlSession session = sqlSessionFactory.openSession(true)) {
            FillEntityMapper mapper = session.getMapper(FillEntityMapper.class);
            assertEquals(1, mapper.insert(entity), "INSERT 必须成功（这正是修复要达到的效果）");
            assertNotNull(entity.getId(), "IdType.AUTO：H2 的自增主键必须回填到实体上");

            FillEntity loaded = mapper.selectById(entity.getId());
            assertNotNull(loaded, "刚插入的行必须能查回来");
            System.out.println("[用例2] INSERT SQL = " + sqlRecorder.singleSql());
            System.out.println("[用例2] 落库后回查 = " + loaded);

            assertEquals(USER_ID, loaded.getCreater(),
                    "creater 必须等于 UserContext 里的用户 id——它只能由 MyBatisAutoFillHandler 写入");
            assertEquals(USER_ID, loaded.getUpdater(),
                    "updater 必须等于 UserContext 里的用户 id（insertFill 末尾会调用 updateFill）");

            // ↓↓↓ 意外发现，见类注释「本测试顺带发现的缺口」：时间字段没有自己的 fill 注解时，
            // handler 虽然把值写进了内存里的实体，但这个列根本没进 INSERT。
            assertNotNull(entity.getCreateTime(),
                    "handler 里 `if (metaObject.hasSetter(\"createTime\"))` 成立，值确实被写到内存对象上了"
                            + "（这条断言用来区分「handler 没跑」和「handler 跑了但列没进 SQL」）");
            assertNotNull(entity.getUpdateTime(), "updateTime 同理，也被写到了内存对象上");
            assertNull(loaded.getCreateTime(),
                    "但 create_time 列没进 INSERT：本测试实体刻意只给 creater/updater 加注解，"
                            + "createTime 没有 @TableField(fill = ...)，于是它的列被包在 "
                            + "<if test=\"createTime != null\"> 里，而这个 if 在 SQL 文本生成时就求值完了"
                            + "（BaseStatementHandler 先 getBoundSql 再 newParameterHandler，"
                            + "而填充发生在 MybatisParameterHandler 的构造函数里）——填充永远晚一步；"
                            + "所以数据库里这一列是 NULL。若将来给时间字段也补上 fill 注解，请把这条断言改成"
                            + "assertEquals 并更新注释。");
            assertNull(loaded.getUpdateTime(), "update_time 同理");
        }
    }

    @Test
    @DisplayName("用例3（对照/已知边界）：带 fill 注解但 UserContext 为空 → 填充器按设计跳过 → NOT NULL 列仍然被数据库拒绝")
    void insertWithFillAnnotationButEmptyUserContextMustStillBeRejected() {
        // 明确的空上下文：模拟未登录，或异步/MQ 链路上上下文没带过来的情况
        UserContext.removeUser();

        FillEntity entity = new FillEntity();
        entity.setName("带注解但未登录");

        try (SqlSession session = sqlSessionFactory.openSession(true)) {
            FillEntityMapper mapper = session.getMapper(FillEntityMapper.class);
            PersistenceException failure = assertThrows(PersistenceException.class,
                    () -> mapper.insert(entity),
                    "handler 里 userId == null 时不会写 creater/updater，NOT NULL 列必须被数据库拒绝"
                            + "——这就是注释里那条「creater 仍可能为 NULL」的边界");
            assertNotNullConstraintViolation(failure, "creater");
        }

        String sql = sqlRecorder.singleSql();
        System.out.println("[用例3] 被数据库拒绝的 SQL = " + sql);
        assertTrue(sql.toLowerCase(Locale.ROOT).contains("creater"),
                "与用例1的差别在这里：字段带了 fill 注解后，MP 认为它会被填充，"
                        + "于是不再给该列包一层 null 判断，列会无条件出现在 INSERT 里，只是绑定值是 NULL；"
                        + "实际 SQL = " + sql);
    }

    /**
     * 断言异常链路的<b>根因</b>是数据库抛出的"NOT NULL 列不允许为空"约束异常，并把它打印出来。
     *
     * @param failure 业务侧看到的异常（MyBatis 会把 JDBC 异常包成 PersistenceException）
     * @param column  期望错误信息里点名的那一列（表里 creater/updater 都是 NOT NULL，第一个报出来的应是 creater）
     */
    private static void assertNotNullConstraintViolation(PersistenceException failure, String column) {
        Throwable root = failure;
        while (root.getCause() != null && root.getCause() != root) {
            root = root.getCause();
        }
        System.out.println("[断言] 数据库拒绝的根因 = " + root.getClass().getName()
                + " / errorCode=" + (root instanceof SQLException s ? s.getErrorCode() : -1)
                + " / sqlState=" + (root instanceof SQLException s ? s.getSQLState() : "n/a")
                + " / message=" + root.getMessage());

        assertTrue(root instanceof SQLIntegrityConstraintViolationException,
                "根因应当是数据库的完整性约束异常（NOT NULL 被违反），实际是 "
                        + root.getClass().getName() + "：" + root.getMessage());
        String message = String.valueOf(root.getMessage()).toUpperCase(Locale.ROOT);
        assertTrue(message.contains("NOT NULL") || message.contains("NULL NOT ALLOWED"),
                "错误信息里应当出现 NOT NULL 相关字样，实际：" + root.getMessage());
        assertTrue(message.contains(column.toUpperCase(Locale.ROOT)),
                "错误信息里应当点名出问题的列 " + column + "，实际：" + root.getMessage());
        if (root instanceof SQLException sqlException) {
            // 钉住 H2 的具体错误码：这是 H2 的 23502（NOT NULL 约束），
            // 不是 MySQL 的 1364（本测试没有、也无法在这里产生 MySQL 的错误码）。
            assertEquals(23502, sqlException.getErrorCode(), "H2 的 NOT NULL 约束错误码");
            assertEquals("23502", sqlException.getSQLState(), "H2 的 SQLState 与错误码同值");
        }
    }

    // ------------------------------------------------------------------
    // 测试自带的最小夹具：两个 POJO + 两个 Mapper + 一个 SQL 拦截器
    // ------------------------------------------------------------------

    /**
     * 记录真正下发给数据库的 SQL。挂在 {@link Executor#update} 上，拿到的是动态 SQL 求值
     * <b>之后</b>的语句——也就是"哪些列真的进了 INSERT"，正是本测试关心的东西。
     */
    @Intercepts(@Signature(type = Executor.class, method = "update",
            args = {MappedStatement.class, Object.class}))
    static class SqlRecorder implements Interceptor {

        private final List<String> statements = new ArrayList<>();

        @Override
        public Object intercept(Invocation invocation) throws Throwable {
            MappedStatement mappedStatement = (MappedStatement) invocation.getArgs()[0];
            Object parameter = invocation.getArgs()[1];
            statements.add(mappedStatement.getId() + " => "
                    + mappedStatement.getBoundSql(parameter).getSql());
            return invocation.proceed();
        }

        void clear() {
            statements.clear();
        }

        /** 取本次用例里唯一一条被拦截到的 SQL（每个用例都只跑一条 INSERT）。 */
        String singleSql() {
            assertEquals(1, statements.size(), "预期每个用例只下发一条 INSERT，实际拦截到 " + statements);
            return statements.getFirst();
        }
    }
}

/**
 * 模拟"修复前"的实体：除了映射用的 {@code @TableName/@TableId}，<b>没有任何</b>
 * {@code @TableField(fill = ...)}——和当初 29 个实体一模一样。
 */
@TableName("autofill_no_fill")
class NoFillEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String name;

    /** 修复前：没有 fill 注解 ⇒ 填充器不会执行 ⇒ 这个值永远是 null。 */
    private Long creater;

    private LocalDateTime createTime;

    private Long updater;

    private LocalDateTime updateTime;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public Long getCreater() {
        return creater;
    }

    public void setCreater(Long creater) {
        this.creater = creater;
    }

    public LocalDateTime getCreateTime() {
        return createTime;
    }

    public void setCreateTime(LocalDateTime createTime) {
        this.createTime = createTime;
    }

    public Long getUpdater() {
        return updater;
    }

    public void setUpdater(Long updater) {
        this.updater = updater;
    }

    public LocalDateTime getUpdateTime() {
        return updateTime;
    }

    public void setUpdateTime(LocalDateTime updateTime) {
        this.updateTime = updateTime;
    }

    @Override
    public String toString() {
        return "NoFillEntity{id=" + id + ", name=" + name + ", creater=" + creater
                + ", createTime=" + createTime + ", updater=" + updater + ", updateTime=" + updateTime + '}';
    }
}

/**
 * 模拟"修复后"的实体：creater 只触发 INSERT，updater 触发 INSERT/UPDATE
 * （与各模块 {@code MyBatisAutoFillRegistrationTest} 断言的写法一致）。
 */
@TableName("autofill_fill")
class FillEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String name;

    @TableField(fill = FieldFill.INSERT)
    private Long creater;

    private LocalDateTime createTime;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private Long updater;

    private LocalDateTime updateTime;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public Long getCreater() {
        return creater;
    }

    public void setCreater(Long creater) {
        this.creater = creater;
    }

    public LocalDateTime getCreateTime() {
        return createTime;
    }

    public void setCreateTime(LocalDateTime createTime) {
        this.createTime = createTime;
    }

    public Long getUpdater() {
        return updater;
    }

    public void setUpdater(Long updater) {
        this.updater = updater;
    }

    public LocalDateTime getUpdateTime() {
        return updateTime;
    }

    public void setUpdateTime(LocalDateTime updateTime) {
        this.updateTime = updateTime;
    }

    @Override
    public String toString() {
        return "FillEntity{id=" + id + ", name=" + name + ", creater=" + creater
                + ", createTime=" + createTime + ", updater=" + updater + ", updateTime=" + updateTime + '}';
    }
}

/** 修复前的 Mapper：只能用 BaseMapper 的默认 CRUD。 */
interface NoFillEntityMapper extends BaseMapper<NoFillEntity> {
}

/** 修复后的 Mapper：同样只有默认 CRUD，差别只在实体上的 fill 注解。 */
interface FillEntityMapper extends BaseMapper<FillEntity> {
}
