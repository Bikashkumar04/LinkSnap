# -------- BUILD STAGE --------
FROM eclipse-temurin:21-jdk AS build

WORKDIR /app

COPY .mvn .mvn
COPY mvnw .
COPY pom.xml .

RUN chmod +x mvnw

# Download dependencies (better approach)
RUN ./mvnw clean package -DskipTests || true

# Copy source after dependencies
COPY src ./src

# Final build
RUN ./mvnw clean package -DskipTests

# -------- RUN STAGE --------
FROM eclipse-temurin:21-jre

WORKDIR /app

# Copy already built jar (IMPORTANT)
COPY target/LinkSnap-0.0.1-SNAPSHOT.jar app.jar

EXPOSE 8080

ENTRYPOINT ["java", "-jar", "app.jar"]