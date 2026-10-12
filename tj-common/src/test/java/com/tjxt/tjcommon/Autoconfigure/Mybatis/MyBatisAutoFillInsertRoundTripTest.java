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
 * 审计字段自动填充的「真实 INSERT 往返」验证测试：用 H2 内存库（{@code MODE=MySQL}）跑真正的
 * MyBatis-Plus {@link SqlSession}，证明「填充器不执行 ⇒ MP 省掉列 ⇒ 数据库拒绝」这条链路。
 *
 * <h2>为什么需要它</h2>
 * <p>历史 bug：全仓 29 个实体的字段上一个 {@code @TableField(fill = ...)} 都没有，
 * 而 MP 3.5.x 的 {@code MybatisParameterHandler} 只在 {@code TableInfo.isWithInsertFill()}
 * 为 true 时才调用 {@link MyBatisAutoFillHandler}，这个标志<b>纯由注解推导</b>。
 * 于是填充器从不执行 ⇒ {@code creater/updater} 保持 null ⇒ MP 默认的
 * {@code FieldStrategy.NOT_NULL} 把这两列从 INSERT 里省掉 ⇒ 表里这两列是
 * {@code bigint NOT NULL} 且没有 {@code DEFAULT} ⇒ MySQL 严格模式报
 * {@code 1364 Field 'creater' doesn't have a default value} ⇒ 接口 500。</p>
 *
 * <p>修复内容：29 个实体补上注解，各模块新增 {@code MyBatisAutoFillRegistrationTest}。
 * 但那些测试<b>只断言了 MP 的"填充门"是否打开</b>（{@code isWithInsertFill()/isWithUpdateFill()}），
 * 没有任何一次真实的数据库往返——"门开着"≠"值真的写进去了"，更≠"原来的报错真的消失了"。
 * 本测试补上这一段：手工搭 MP 的 {@code SqlSessionFactory}（不起 Spring 容器、不连中间件），
 * 建一张 {@code creater/updater bigint NOT NULL} 且无默认值的表，真插、真查、真报错。</p>
 *
 * <h2>三个用例各自证明什么</h2>
 * <ol>
 *   <li><b>用例 1（复现 bug）</b>：实体<b>不带</b> {@code @TableField(fill = ...)}（模拟修复前），
 *       {@code UserContext} 里有用户。断言：INSERT 被数据库拒绝（NOT NULL 约束异常），
 *       且<b>被拒绝的那条 SQL 里根本没有 {@code creater/updater} 列</b>（用 Executor 拦截器捕获真实 SQL）。
 *       第二条断言才是关键：它把"列被省掉"从推断变成了直接观测。</li>
 *   <li><b>用例 2（证明修复）</b>：同样的表、同样的 {@code UserContext}，实体改成带
 *       {@code fill = INSERT / INSERT_UPDATE}，并把 {@link MyBatisAutoFillHandler} 通过
 *       {@code GlobalConfig.setMetaObjectHandler(...)} 注册进去（等价于生产里
 *       {@code MybatisPlusConfig#metaObjectHandler()} 那个 Bean）。断言：INSERT 成功，
 *       回查 {@code creater == updater == UserContext} 里的用户 id（字段故意不手工 set，
 *       值只能来自填充器）。顺带观测到时间字段的缺口，见下一节。</li>
 *   <li><b>用例 3（对照 / 已知边界）</b>：带注解，但 {@code UserContext} 为空（未登录、或上下文没传过来）。
 *       {@link MyBatisAutoFillHandler} 按设计跳过 {@code creater/updater}（{@code userId == null} 时直接不填），
 *       插入仍然被数据库拒绝。这正是注释里那条"未登录时 {@code creater} 仍可能为 NULL"的边界：
 *       加注解只能保证"填充器会被调用"，<b>不能保证"一定有值"</b>。</li>
 * </ol>
 *
 * <h2>本测试顺带发现的缺口：时间字段的值进不了 INSERT</h2>
 * <p>用例 2 实测：{@code creater/updater} 正确落库，但 {@code create_time/update_time}
 * 在数据库里是 <b>NULL</b>——尽管 {@link MyBatisAutoFillHandler} 确实把值写到了内存里的实体对象上
 * （用例 2 对 {@code entity.getCreateTime()} 也做了断言，用来区分"handler 没跑"和
 * "handler 跑了但列没进 SQL"）。原因是 MP 的执行顺序：{@code BaseStatementHandler} 先
 * {@code mappedStatement.getBoundSql(...)}（此刻动态 {@code <if>} 已经求值完），之后才
 * {@code newParameterHandler(...)}，而填充发生在 {@code MybatisParameterHandler} 的构造函数里
 * ——<b>填充永远晚于 SQL 文本生成</b>。字段没有 {@code @TableField(fill = ...)} 时，
 * 它的列被包在 {@code <if test="createTime != null">} 里，求值时还是 null ⇒ 列根本不进 INSERT。</p>
 * <p>所以 {@link MyBatisAutoFillHandler} 注释里"createTime/updateTime 不需要自己的 fill 注解"
 * 这句<b>至少对 INSERT 不成立</b>。对照 {@code db/schema.sql} 的推论（<b>未</b>在 MySQL 上验证）：
 * {@code course_teacher} 的 {@code create_time/update_time} 是 {@code datetime NOT NULL} 且无默认值，
 * 而 {@code CourseTeacher} 这两个字段没有 fill 注解 ⇒ 即便补上了 creater/updater 注解，
 * 往 course_teacher 插数据在 MySQL 严格模式下仍会报 1364（这次轮到 create_time）。
 * 其余 83 处 NOT NULL 的时间列都带 DEFAULT，不会报错，但 handler 想写的时间戳同样没落库。</p>
 *
 * <h2>这个测试证明不了什么（如实说明）</h2>
 * <ul>
 *   <li><b>用 H2 代替了真实 MySQL</b>：JDBC URL 是 {@code MODE=MySQL}，只是语法/行为上贴近 MySQL，
 *       H2 里没有 MySQL 的 {@code sql_mode} 严格模式开关（H2 本身就拒绝 NOT NULL 列缺值/为 NULL）。
 *       所以本测试证明的是「填充器不执行 ⇒ MP 把列从 INSERT 里省掉 ⇒ 数据库拒绝」这条<b>链路</b>，
 *       <b>不是</b> MySQL 那个具体报错。</li>
 *   <li><b>证明不了错误码 1364</b>：H2 抛的是它自己的 {@code JdbcSQLIntegrityConstraintViolationException}
 *       （错误码 {@code 23502}、文案 {@code NULL not allowed for column "creater"}），
 *       与 MySQL 的 {@code 1364 Field 'creater' doesn't have a default value} 不是同一个东西
 *       （异常类型、错误码、文案都不同）。MySQL 侧的 1364 依旧<b>只是依据 MySQL 文档的推断</b>。</li>
 *   <li><b>证明不了 MySQL 上错误码的分化</b>：用例 1（列被省掉）和用例 3（列在、值为 NULL）
 *       在 H2 上是<b>同一个</b> 23502 异常；而在 MySQL 上按文档应当分化成两个不同的错误号——
 *       缺列是 {@code 1364}，显式 NULL 是 {@code 1048 Column 'creater' cannot be null}。
 *       也就是说：补上 fill 注解后，未登录链路上的失败形态会从"1364 缺列"变成"1048 显式 NULL"，
 *       依然会 500（本测试能证明"仍然失败"，证明不了"错误号变成 1048"）。</li>
 *   <li><b>真实 MySQL 上从未跑过</b>：开发机没有 MySQL（3306 未监听、Docker Desktop 未运行、
 *       无 mysql 客户端），CI 也没有 MySQL 服务，所以这条链路在 MySQL 上依然没有实证。</li>
 *   <li><b>表结构是手写的镜像</b>：这里的 DDL 是照着 {@code db/schema.sql} 里
 *       {@code creater/updater bigint NOT NULL} 且无 {@code DEFAULT} 的那一档手抄的，
 *       不是从 {@code schema.sql} 执行的；若生产 DDL 改了（例如补上 {@code DEFAULT 0}），
 *       本测试不会跟着变。它验证的是"机制"，不是"某张真实的表"。</li>
 *   <li><b>不覆盖 UPDATE</b>：只跑了 INSERT（{@code insertFill}），没跑 {@code updateFill}
 *       （"谁改的"在更新时的维护）与批量插入。</li>
 *   <li><b>不覆盖生产插件链与跨线程上下文</b>：没注册 {@code MybatisPlusInterceptor}
 *       （分页/乐观锁/动态表名/非法 SQL 拦截），也没有验证 {@code @Async}/虚拟线程下
 *       {@code UserContext} 的传递（那只在真实服务里才成立，见 {@code ThreadContextSnapshot}）。</li>
 *   <li><b>不覆盖"注解写错位置"</b>：比如 fill 写在 {@code createTime} 上却漏了 {@code creater}，
 *       门照样是开的（{@code isWithInsertFill()} 为 true），插入照样可能被拒绝——用例 3 就是这种形态。</li>
 * </ul>
 *
 * <p>如果用例 1 的 H2 <b>没有</b>拒绝这次插入，那说明的是：在这套 DDL 下"缺值"能被数据库容忍
 * （列可空、或有默认值、或该方言不做检查），此时"漏注解会 500"这个结论就<b>不能</b>由本测试支撑，
 * 需要回到 {@code schema.sql} 核对列定义——而不是反过来认为填充器没问题。</p>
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
