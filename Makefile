# Every target runs a task this build has: the plugins of build.gradle (java, application,
# maven-publish) and the tasks registered in build.gradle and gradle/distribution.gradle. There is
# no target for a tool the build does not use.

# every target goes through this, so a change of how Gradle is started lives in one place
GRADLE := ./gradlew

.DEFAULT_GOAL := help

.PHONY: help build build-fast test clean run install-dist dist distribution-checksums \
	release-distribution chain-fixtures jar javadoc dependencies dependency-updates \
	version-catalog-format version-catalog-update publish-local jacoco-report tag-release \
	spotless spotless-java spotless-misc

help:
	@echo "lethenon - make targets"
	@echo ""
	@echo "  build                   clean build: tests, javadoc and the checks (the everyday gate)"
	@echo "  build-fast              assemble without running tests"
	@echo "  test                    tests only, with the summary of what ran"
	@echo "  clean                   remove build output"
	@echo ""
	@echo "  spotless                format everything (run before committing)"
	@echo "  spotless-java           Java sources only"
	@echo "  spotless-misc           the Gradle scripts, the Markdown files and .gitignore"
	@echo ""
	@echo "  run ARGS='...'          run the command line, e.g. make run ARGS='--help'"
	@echo "  install-dist            the command line as a folder with start scripts (build/install)"
	@echo "  dist                    the zip and the tar.gz of the command line"
	@echo "  distribution-checksums  dist, and the SHA-256 and SHA-512 files next to the archives"
	@echo "  release-distribution    distribution-checksums, and the signatures where a key is set"
	@echo ""
	@echo "  chain-fixtures          write src/test/resources/chain again (after an encoding change)"
	@echo ""
	@echo "  jar                     the library jar"
	@echo "  javadoc                 the javadoc"
	@echo "  jacoco-report           write the coverage report"
	@echo "  dependencies            print the dependency tree"
	@echo "  dependency-updates      report newer versions of dependencies and plugins"
	@echo "  version-catalog-format  sort and format gradle/libs.versions.toml"
	@echo "  version-catalog-update  write the newer versions into the catalog"
	@echo "  publish-local           install into the local Maven repository"
	@echo "  tag-release             PUBLISHES: the RELEASE tag triggers publish.yml (needs CONFIRM=yes)"

build:
	$(GRADLE) clean build

build-fast:
	$(GRADLE) assemble -x test

test:
	$(GRADLE) test

clean:
	$(GRADLE) clean

spotless:
	$(GRADLE) spotlessApply

spotless-java:
	$(GRADLE) spotlessJavaApply

spotless-misc:
	$(GRADLE) spotlessMiscApply

# usage: make run ARGS='--help'
run:
	$(GRADLE) run --args='$(ARGS)'

install-dist:
	$(GRADLE) installDist

dist:
	$(GRADLE) distZip distTar

distribution-checksums:
	$(GRADLE) distributionChecksums

release-distribution:
	$(GRADLE) releaseDistribution

# fresh keys every run, and no private key is written (build.gradle, writeChainFixtures)
chain-fixtures:
	$(GRADLE) writeChainFixtures

jar:
	$(GRADLE) jar

javadoc:
	$(GRADLE) javadoc

dependencies:
	$(GRADLE) dependencies

dependency-updates:
	$(GRADLE) dependencyUpdates

version-catalog-format:
	$(GRADLE) versionCatalogFormat

version-catalog-update:
	$(GRADLE) versionCatalogUpdate

publish-local:
	$(GRADLE) publishToMavenLocal

jacoco-report:
	$(GRADLE) jacocoTestReport

# Tagging is publishing: .github/workflows/publish.yml triggers on 'RELEASE-*' tag pushes. Decide
# whether to upload BEFORE the tag, not after it.
tag-release:
	@test "$(CONFIRM)" = "yes" || { \
		echo "tag-release creates a RELEASE tag, and pushing it triggers publish.yml, which uploads"; \
		echo "to Maven Central. Re-run with CONFIRM=yes if that is intended."; \
		exit 1; }
	$(GRADLE) tagRelease
