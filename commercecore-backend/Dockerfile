# ---- Build stage ----
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /app
COPY pom.xml .
ARG MAVEN_ARGS
RUN mvn -B ${MAVEN_ARGS} dependency:go-offline
COPY src ./src
RUN mvn -B ${MAVEN_ARGS} clean package -DskipTests

# ---- Run stage ----
FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
RUN addgroup -S spring && adduser -S spring -G spring
COPY --from=build /app/target/commercecore-backend.jar app.jar
RUN mkdir logs && chown spring:spring app.jar logs
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=45.0 -XX:+UseSerialGC -XX:ActiveProcessorCount=2 -Xss512k -XX:+ExitOnOutOfMemoryError"
USER spring
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
