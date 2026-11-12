# Seata 2.5.0 不把 MySQL 驱动放进运行镜像。
# 先下载驱动，再复制到 Seata 约定的 /lib/jdbc 目录，避免把第三方 jar 直接提交到仓库。
# 与 k8s/build-images.ps1 统一使用的 Maven 基础镜像，构建阶段只负责下载 JDBC 驱动。
FROM maven:3.9-eclipse-temurin-25 AS mysql-driver

RUN mvn -B -ntp dependency:get \
    -Dartifact=com.mysql:mysql-connector-j:8.0.33 \
    -Dtransitive=false

FROM apache/seata-server:2.5.0

RUN mkdir -p /lib/jdbc
COPY --from=mysql-driver /root/.m2/repository/com/mysql/mysql-connector-j/8.0.33/mysql-connector-j-8.0.33.jar /lib/jdbc/mysql-connector-j.jar
