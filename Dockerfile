FROM maven:3.9-eclipse-temurin-21-alpine AS builder

WORKDIR /usr/src/app

COPY pom.xml .
RUN mvn dependency:go-offline

COPY src ./src
RUN mvn package -DskipTests

FROM eclipse-temurin:21-jre-alpine

COPY --from=builder /usr/src/app/target/*.jar /xt-ehr-projectathon-gateway.jar

EXPOSE 8080

ENTRYPOINT ["java", "-jar", "/xt-ehr-projectathon-gateway.jar"]