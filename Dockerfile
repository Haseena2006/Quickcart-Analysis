# Stage 1: Build React frontend
FROM node:20-alpine AS frontend-build

WORKDIR /frontend

COPY frontend/package*.json ./
RUN npm install

COPY frontend/ ./
RUN npm run build


# Stage 2: Build Spring Boot backend
FROM maven:3.9.9-eclipse-temurin-21 AS backend-build

WORKDIR /app

COPY backend/pom.xml backend/pom.xml
COPY backend/src backend/src

# Copy React production build into Spring Boot static folder
COPY --from=frontend-build /frontend/dist backend/src/main/resources/static

RUN mvn -f backend/pom.xml clean package -DskipTests


# Stage 3: Run the application
FROM eclipse-temurin:21-jre

WORKDIR /app

COPY --from=backend-build /app/backend/target/*.jar app.jar

EXPOSE 8080

ENTRYPOINT ["java", "-jar", "app.jar"]
