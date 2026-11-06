# =====================================================================
#  VietGo - ban demo online tren Render (goi mien phi 512MB RAM)
#  Goi mien phi khong du RAM cho SQL Server nen ban online dung H2
#  (du lieu mau sinh lai moi lan khoi dong). Ban nop bai chay tren may
#  dung SQL Server. Ban online kem SQL Server: docker/Dockerfile.sqlserver
# =====================================================================
FROM maven:3.9.6-eclipse-temurin-17 AS build
WORKDIR /app
COPY pom.xml .
RUN mvn -q dependency:go-offline
COPY src ./src
RUN mvn -q clean package -DskipTests

FROM eclipse-temurin:17-jre
WORKDIR /app
COPY --from=build /app/target/*.jar app.jar
ENV SPRING_PROFILES_ACTIVE=h2 \
    SPRING_THYMELEAF_CACHE=true \
    TZ=Asia/Ho_Chi_Minh \
    JAVA_TOOL_OPTIONS="-Xmx320m -Xss512k -XX:MaxMetaspaceSize=150m -XX:ReservedCodeCacheSize=48m -XX:+UseSerialGC -XX:TieredStopAtLevel=1"
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
