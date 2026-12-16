# Build jar bằng Maven Wrapper, chạy bằng JRE 21 (thiết kế 2.1.6)
FROM eclipse-temurin:21-jdk AS build
WORKDIR /src
COPY .mvn .mvn
COPY mvnw pom.xml ./
# clone trên Windows có thể mất quyền thực thi của mvnw
RUN chmod +x mvnw
RUN ./mvnw -B -q dependency:go-offline
COPY src src
RUN ./mvnw -B -q package -DskipTests -Dspotless.check.skip=true

FROM eclipse-temurin:21-jre
ENV TZ=Asia/Ho_Chi_Minh
WORKDIR /app
RUN useradd --system --uid 1001 wms
COPY --from=build /src/target/wms-backend-*.jar app.jar
USER wms
EXPOSE 8080
ENTRYPOINT ["java", "-Duser.timezone=Asia/Ho_Chi_Minh", "-jar", "/app/app.jar"]
