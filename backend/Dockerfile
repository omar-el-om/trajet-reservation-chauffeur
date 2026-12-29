FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /src
# Les dépendances d'abord : elles restent en cache tant que les pom.xml ne changent pas.
COPY pom.xml .
COPY core/pom.xml core/
COPY app/pom.xml app/
RUN mvn -B -q dependency:go-offline -DexcludeGroupIds=fr.trajet || true
COPY . .
RUN mvn -B -q package -DskipTests

FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /src/app/target/trajet.jar .
RUN useradd --uid 10001 --no-create-home trajet
USER trajet
EXPOSE 8080
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "trajet.jar"]
