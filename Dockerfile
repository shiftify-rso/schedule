# The JAR is built outside the image: by Gradle on the dev machine (Tilt) or by CI's test job, so the image
# holds the JAR that was tested.
FROM eclipse-temurin:25-jre-jammy
WORKDIR /app
COPY --chown=10001:10001 build/libs/schedule-0.1.0-SNAPSHOT.jar /app/schedule.jar
USER 10001:10001
EXPOSE 8080
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "/app/schedule.jar"]
