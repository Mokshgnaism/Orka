FROM eclipse-temurin:24-jre-alpine
# The client only: scripts run in the Docker of the computer, through its socket. That needs root here.
RUN apk add --no-cache docker-cli
WORKDIR /app
COPY ./target/ScriptExecutor-0.0.1-SNAPSHOT.jar app.jar
ENTRYPOINT ["java", "-jar", "app.jar"]
