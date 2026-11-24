# ==========================================
# Stage 1: Build the application
# ==========================================
# Use the JDK image
FROM maven:3.9-eclipse-temurin-21 AS builder
WORKDIR /app

# 1. Copy only the pom.xml (or build.gradle) first
# This creates a cached layer for dependencies. If you don't change the pom.xml, 
# Docker won't re-download all your dependencies on every build.
COPY pom.xml .

# 2. Download dependencies
RUN mvn dependency:go-offline

# 3. Copy the actual source code
COPY src ./src

# 4. Build the application (skipping tests here because CI will run them)
RUN mvn clean package -DskipTests

# ==========================================
# Stage 2: Run the application (Production)
# ==========================================
# Use a lightweight JRE (Java Runtime Environment) for the final image
FROM eclipse-temurin:21-jre-alpine
WORKDIR /app

# Copy ONLY the built .jar file from the builder stage
COPY --from=builder /app/target/*.jar app.jar

# Expose the default Spring Boot port
EXPOSE 8080

# Add a healthcheck
# This assumes you have Spring Boot Actuator enabled for /actuator/health
HEALTHCHECK --interval=30s --timeout=3s \
  CMD wget -qO- http://localhost:8080/actuator/health || exit 1

# Start the application
ENTRYPOINT ["java", "-jar", "app.jar"]