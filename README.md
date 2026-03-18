### Java Spring template project

This project is based on a GitLab [Project Template](https://docs.gitlab.com/ee/gitlab-basics/create-project.html).

Improvements can be proposed in the [original project](https://gitlab.com/gitlab-org/project-templates/spring).

### CI/CD with Auto DevOps

This template is compatible with [Auto DevOps](https://docs.gitlab.com/ee/topics/autodevops/).

If Auto DevOps is not already enabled for this project, you can [turn it on](https://docs.gitlab.com/ee/topics/autodevops/#enabling-auto-devops) in the project settings.

### How to create the certificates

```bash
keytool -genkeypair \
-alias gateway \
-keyalg RSA -keysize 2048 \
-storetype PKCS12 \
-keystore src/main/resources/gateway-keystore.p12 \
-storepass changeit \
-validity 365 \
-dname "CN=localhost"
```

```bash
keytool -exportcert -alias gateway \
-keystore src/main/resources/gateway-keystore.p12 \
-storepass changeit -file src/main/resources/gateway.cer
```

```bash
# Import into a truststore
keytool -importcert -alias gateway \
-keystore src/main/resources/gateway-truststore.p12 \
-storetype PKCS12 -storepass changeit \
-file src/main/resources/gateway.cer -noprompt
```