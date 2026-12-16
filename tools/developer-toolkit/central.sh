#!/usr/bin/env bash
# GitHub-hosted runners can share an exhausted Central quota. Keep the same
# coordinates. A candidate can explicitly use the mirror after Central returned
# 429 on large downloads even though the small probe succeeded.
set -eu
path=org/jdom/jdom2/2.0.6/jdom2-2.0.6.pom
central=https://repo.maven.apache.org/maven2
if [[ ${1:-} == --mirror ]] || ! curl -fsS --max-time 15 "$central/$path" >/dev/null; then
  central=https://maven-central.storage-download.googleapis.com/maven2
  curl -fsS --max-time 15 "$central/$path" >/dev/null
  mkdir -p "$HOME/.gradle/init.d"
  cat >"$HOME/.gradle/init.d/shows-central.gradle" <<'GRADLE'
settingsEvaluated { config ->
    [config.pluginManagement.repositories, config.dependencyResolutionManagement.repositories].each { repos ->
        repos.withType(org.gradle.api.artifacts.repositories.MavenArtifactRepository).configureEach { repo ->
            if (repo.url.host == 'repo.maven.apache.org') {
                repo.url = 'https://maven-central.storage-download.googleapis.com/maven2/'
            }
        }
    }
}
GRADLE
fi
echo "Shows Central repository: $central"
echo "SHOWS_CENTRAL=$central" >> "$GITHUB_ENV"
