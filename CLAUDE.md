# Правила проекта
- Каждое изменение мода = новая версия: поднимать `version` в gradle.properties (semver) и дописывать CHANGELOG.md. Jar: build/libs/itemedit-gui-<версия>.jar.
- Сборка: JAVA_HOME=/nix/store/a50pz8nryi04kiz32hs35rx0zhfryqif-openjdk-25.0.5.0.3+1/lib/openjdk ./gradlew build -x test -Dorg.gradle.java.home=$JAVA_HOME
