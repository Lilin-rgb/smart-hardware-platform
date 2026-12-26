# =============================================================================
# 智能硬件数据平台 — Spring Boot 后端镜像（多阶段构建）
# =============================================================================

FROM maven:3.9-eclipse-temurin-17 AS builder
WORKDIR /build

COPY pom.xml .
RUN mvn -B dependency:go-offline

COPY src ./src
RUN mvn -B clean package -DskipTests

FROM eclipse-temurin:17-jre-alpine
WORKDIR /app

ENV TZ=Asia/Shanghai
RUN apk add --no-cache tzdata wget fontconfig font-dejavu \
    && cp /usr/share/zoneinfo/Asia/Shanghai /etc/localtime \
    && echo "Asia/Shanghai" > /etc/timezone

COPY --from=builder /build/target/smart-hardware-backend-*.jar /app/app.jar

EXPOSE 8080

# 保留 -Djava.net.preferIPv4Stack=true，与本地 start.sh 启动参数一致
ENTRYPOINT ["java", "-Dfile.encoding=UTF-8", "-Djava.net.preferIPv4Stack=true", "-jar", "/app/app.jar"]
