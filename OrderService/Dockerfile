FROM eclipse-temurin:21-jdk-alpine
WORKDIR /app
RUN apk add --no-cache curl \
    && curl -fsSL https://repo1.maven.org/maven2/org/postgresql/postgresql/42.7.4/postgresql-42.7.4.jar -o postgresql.jar
COPY Main.java .
RUN javac -cp postgresql.jar Main.java
EXPOSE 8082
CMD ["java", "-cp", ".:postgresql.jar", "Main"]