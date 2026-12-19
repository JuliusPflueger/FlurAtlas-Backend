FROM maven:3.9-eclipse-temurin-21-alpine AS build

WORKDIR /workspace

COPY pom.xml .
COPY src ./src
RUN mvn -q -DskipTests package

FROM eclipse-temurin:21-jre

ENV TZ=Europe/Berlin
ENV SPRING_PROFILES_ACTIVE=default
ENV PORT=8080
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=70.0 -XX:+ExitOnOutOfMemoryError"

WORKDIR /opt/app

COPY --from=build /workspace/target/fluratlas-backend.jar /opt/app/fluratlas-backend.jar

EXPOSE 8080

ENTRYPOINT ["sh", "-c", "java -Duser.timezone=${TZ} -Dserver.port=${PORT} -Dspring.profiles.active=${SPRING_PROFILES_ACTIVE} -jar /opt/app/fluratlas-backend.jar"]
