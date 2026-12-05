# ---- Build stage: the kitchen ----
FROM eclipse-temurin:21-jdk AS build
WORKDIR /build
COPY mvnw pom.xml ./
COPY .mvn .mvn
# Windows checkouts use CRLF line endings, which Linux cannot run
RUN sed -i 's/\r$//' mvnw && chmod +x mvnw
COPY src src
RUN --mount=type=cache,target=/root/.m2 ./mvnw -B -ntp -DskipTests package

# ---- Run stage: the serving tray ----
FROM eclipse-temurin:21-jre
WORKDIR /app
RUN useradd --system --create-home trueup
COPY --from=build /build/target/*.jar app.jar
USER trueup
EXPOSE 8080
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "app.jar"]