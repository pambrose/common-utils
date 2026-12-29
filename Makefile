.PHONY: default help clean stop build lint detekt zizmor actionlint advisories smoke-test ci refresh tests test-jdks tree depends \
	versions versions-all kdocs \
	coverage coverage-html coverage-xml coverage-log coverage-verify coverage-open coverage-packages \
	coverage-modules coverage-clean mutation abi-check abi-update \
	publish-local publish-local-snapshot publish-snapshot publish-maven-central upgrade-wrapper \
	release release-check release-review _confirm-release release-tag release-promote \
	_check-gpg-env _check-maven-central-env _require-version _require-gradle-version

VERSION := $(shell sed -n 's/^version=\(.*\)/\1/p' gradle.properties)
GRADLE_VERSION := $(shell sed -n 's/^gradle-wrapper = "\(.*\)"/\1/p' gradle/libs.versions.toml)
# VERSION with its dots escaped, for the extended regexes release-check matches it with
VERSION_RE := $(subst .,\.,$(VERSION))

# `make release` publishes only from a clean, up-to-date checkout of this branch whose GitHub CI has passed: develop,
# where pull requests go, or master for a hotfix (AGENTS.md's Branches).
RELEASE_BRANCH ?= develop
# The default branch, which holds the last release: GitHub shows it to visitors, the KDocs workflow deploys from it,
# and Dependabot reads its configuration there and raises its alerts against its dependencies. make release
# fast-forwards it to the release (release-promote), and nothing else moves it but a hotfix.
RELEASED_BRANCH := master
# The artifacts every release publishes to Maven Central, as com.pambrose.common-utils:<artifact>, at one version: every
# module settings.gradle.kts includes, the BOM among them, and the -jvm and -js artifacts of each module in the root
# build script's kmpModuleNames. Both lists are read from those files, so adding or removing a module needs no change
# here. The suffixes are the root build script's publishedKmpTargets, which PUBLISHED_TARGETS_ONLY limits every publish
# to; a target added there needs its artifact suffix added here.
MODULES := $(shell sed -n 's/^include("\(.*\)")$$/\1/p' settings.gradle.kts)
KMP_MODULES := $(shell sed -n '/^val kmpModuleNames = setOf($$/,/^)$$/s/^ *"\([^"]*\)",*$$/\1/p' build.gradle.kts)
MAVEN_ARTIFACTS := $(MODULES) $(addsuffix -jvm,$(KMP_MODULES)) $(addsuffix -js,$(KMP_MODULES))
MAVEN_GROUP := com.pambrose.common-utils
MAVEN_CENTRAL_URL := https://repo1.maven.org/maven2/com/pambrose/common-utils
# The files a release bumps to the new version besides gradle.properties, CHANGELOG.md and RELEASE_NOTES.md: README.md's
# install snippets and llms.txt's Version and Install lines. release-check fails if one doesn't mention VERSION, or still
# has the previous release's version in a coordinate, a Maven <version> or llms.txt's Version line.
RELEASE_VERSION_FILES := README.md llms.txt
# The CI jobs that must have passed for the release commit, as workflow-file/job-name, separated by semicolons since
# job names can hold spaces. make release itself runs make tests, which covers lint, ABI checks, the coverage floors and
# the tests of this host's targets, so these are what cover the Linux and Windows native tests, the local publish and
# its smoke test, the KDocs build and the two workflow checks. Renaming one of these jobs, or adding a check a release
# should wait for, means updating this list. The Dependencies and Weekly workflows' jobs are not on it: they gate no
# release by having run, though a failed one, like any failed check on HEAD, still stops release-check.
RELEASE_REQUIRED_JOBS := test.yml/test;test.yml/native-apple;test.yml/native-windows;kdocs.yml/kdocs;zizmor.yml/zizmor;actionlint.yml/actionlint
# The files release-review shows the changes to: what runs when this host builds, tests or publishes (the Makefile, the
# Gradle scripts in either language, any buildSrc or included build-logic build, the wrapper, catalog and properties,
# the JS toolchain's lockfiles, and scripts/), and the workflows whose checks vouch for a commit. make tests also runs
# every test and the code they test, so these are only where to look first.
RELEASE_REVIEW_PATHS := Makefile '*.gradle' '*.gradle.kts' buildSrc build-logic gradle gradle.properties \
	'*/gradle.properties' gradlew gradlew.bat kotlin-js-store scripts .github
# The JDKs `make test-jdks` runs the JVM tests on, besides the 17 toolchain that compiles them. Keep it in step with the
# Weekly workflow's newer-jdk matrix.
TEST_JDKS := 21 25
# The actionlint release `make actionlint`, and through it the actionlint workflow, runs. Dependabot doesn't see it, so
# bump it by hand.
ACTIONLINT_VERSION := v1.7.12
# Passed to every Gradle run that publishes, here and in the Test workflow: the KMP modules then declare only the root
# build script's publishedKmpTargets (jvm and js), so they publish those targets' artifacts and their root artifact, and
# nothing else. make tests and CI's other runs declare every target, so all of them are still compiled and tested.
PUBLISHED_TARGETS_ONLY := -PpublishedTargetsOnly

# The shell command that prints keychain entry $(2) of account $(1).
keychain = security find-generic-password -a "$(1)" -s "$(2)" -w
# Shell text that succeeds when keychain entry $(2) of account $(1) exists. It reads the entry's attributes, never its
# value, so an entry that asks before every read asks nothing here; export_secret catches an empty value when the
# publish reads it.
keychain_has = security find-generic-password -a "$(1)" -s "$(2)" >/dev/null 2>&1

# The publishing secrets are resolved by shell commands that start the publish recipes' command line, and exported
# for the ./gradlew run that ends it, rather than given as prefix assignments on that command (VAR="$(...)" ./gradlew):
# a failing command substitution in a prefix assignment does not stop the command, so ./gradlew would run with the
# secret set to "". $(call export_secret,VAR,command,source) assigns VAR on its own, which takes the substitution's
# exit status, exports it, and stops the recipe if the command fails or prints nothing. The error names the source,
# never a value.
export_secret = $(1)="$$($(2))" && [ -n "$$$(1)" ] || { echo "ERROR: could not read $(3), or it is empty" >&2; exit 1; }; export $(1);

# The signing key, exported from GPG, and its passphrase, from the macOS keychain (entry gradle-signing-password,
# account gpg-signing).
GPG_ENV = \
	$(call export_secret,ORG_GRADLE_PROJECT_signingInMemoryKey,gpg --armor --export-secret-keys "$$GPG_SIGNING_KEY_ID",the GPG secret key GPG_SIGNING_KEY_ID=$$GPG_SIGNING_KEY_ID) \
	$(call export_secret,ORG_GRADLE_PROJECT_signingInMemoryKeyPassword,$(call keychain,gpg-signing,gradle-signing-password),keychain entry 'gradle-signing-password' (account 'gpg-signing')) \
	export ORG_GRADLE_PROJECT_signingInMemoryKeyId="$$GPG_SIGNING_KEY_ID";

# Maven Central's credentials, a user token's name and password from central.sonatype.com, from the macOS keychain, as
# the signing key's passphrase is: the maven-central-username and maven-central-password entries (account
# maven-central), shared by every repository that publishes this way. They reach only the publishing commands, as the
# vanniktech plugin's mavenCentralUsername and mavenCentralPassword, never ~/.gradle/gradle.properties, which every
# Gradle build on the machine is given. Add them once with
#   security add-generic-password -a maven-central -s maven-central-username -U -w
#   security add-generic-password -a maven-central -s maven-central-password -U -w
# each of which asks for the value, so it stays out of the shell's history.
MAVEN_CENTRAL_ENV = \
	$(call export_secret,ORG_GRADLE_PROJECT_mavenCentralUsername,$(call keychain,maven-central,maven-central-username),keychain entry 'maven-central-username' (account 'maven-central')) \
	$(call export_secret,ORG_GRADLE_PROJECT_mavenCentralPassword,$(call keychain,maven-central,maven-central-password),keychain entry 'maven-central-password' (account 'maven-central'))

# The Gradle options of the publish runs, which GPG_ENV and MAVEN_CENTRAL_ENV export the secrets to, so that no process
# holding them outlives the build. --no-daemon runs it in a single-use daemon that exits with it: a daemon would keep
# them in its environment for up to 3 idle hours, and a running one from an earlier build is never handed them. The in-process
# strategy compiles Kotlin in that process, since a Kotlin daemon started from it would inherit them and outlive it.
# --no-configuration-cache keeps whatever the configuration reads from them out of .gradle/configuration-cache. The
# single-use daemon's working directory is this checkout, so it runs with gradle.properties' JVM arguments and heap dumps
# turned off: an OutOfMemoryError would otherwise write its heap, the secrets included, into a .hprof file here. They
# also carry PUBLISHED_TARGETS_ONLY, so a Maven Central publish uploads only the published KMP targets.
PUBLISH_JVMARGS := $(shell sed -n 's/^org\.gradle\.jvmargs=//p' gradle.properties) -XX:-HeapDumpOnOutOfMemoryError
PUBLISH_GRADLE_OPTS := --no-daemon --no-configuration-cache -Pkotlin.compiler.execution.strategy=in-process \
	"-Dorg.gradle.jvmargs=$(PUBLISH_JVMARGS)" $(PUBLISHED_TARGETS_ONLY)

# The commit a release publishes and tags: HEAD when make starts. It is exported, so every step make release runs gets
# the same commit: release-check verifies it, and publish-maven-central, release-tag and release-promote act only while
# HEAD is still this commit and the working tree is clean, however long make tests and the confirmation took. Run on
# their own, they check that against HEAD as it was when they started; pass RELEASE_SHA=<full sha> to name the commit
# instead.
ifndef RELEASE_SHA
RELEASE_SHA := $(shell git rev-parse -q --verify HEAD 2>/dev/null)
endif
export RELEASE_SHA

# Shell text that fails, ending its error with $(1), unless HEAD is RELEASE_SHA and the working tree is clean.
check_release_commit = \
	head=$$(git rev-parse HEAD) && [ -n "$(RELEASE_SHA)" ] && [ "$$head" = "$(RELEASE_SHA)" ] \
		|| { echo "ERROR: HEAD is $$head, not $(RELEASE_SHA), the commit being released; $(1)" >&2; exit 1; }; \
	[ -z "$$(git status --porcelain)" ] \
		|| { echo "ERROR: the working tree is not clean; $(1)" >&2; exit 1; };

# Shell text that sets prev to the previous release, the CHANGELOG.md section below VERSION's, which release-check and
# release-review judge the release against, and fails unless it is a plain X.Y.Z version. Both put it in a URL, a tag
# name or a regex: a heading such as [6.0.0/core-utils-6.0.0.pom#] would pass release-review's Maven Central check,
# since curl drops the URL's fragment and fetches 6.0.0's POM, while naming a tag that anyone able to create tags
# could make. The error doesn't print the heading, which could hold control characters.
read_prev_release = \
	prev=$$(awk -v h='\#\# [$(VERSION)]' 'f && /^\#\# \[/ { sub(/^\#\# \[/, ""); sub(/\].*/, ""); print; exit } index($$0, h) == 1 { f = 1 }' CHANGELOG.md); \
	[ -n "$$prev" ] || { echo "ERROR: CHANGELOG.md has no release section below [$(VERSION)]" >&2; exit 1; }; \
	printf '%s\n' "$$prev" | grep -qxE '[0-9]+\.[0-9]+\.[0-9]+' \
		|| { echo "ERROR: the release section below [$(VERSION)] in CHANGELOG.md is not headed by an X.Y.Z version" >&2; exit 1; };

default: help

help:  ## Show this help (list of targets)
	@awk 'BEGIN {FS = ":.*?## "; printf "Usage: make <target>\n\nTargets:\n"} \
		/^[a-zA-Z0-9_-]+:.*?## / {printf "  \033[36m%-24s\033[0m %s\n", $$1, $$2}' $(MAKEFILE_LIST)

clean: ## Run gradle clean
	./gradlew clean

stop: ## Stop the Gradle daemon
	./gradlew --stop

# koverVerify depends on the instrumented test tasks, so without excluding it the KMP modules'
# jvmTest still runs despite -x test -x allTests.
build: ## Build without running tests
	./gradlew build -x test -x allTests -x koverVerify

lint: ## Run Kotlinter and Detekt
	./gradlew lintKotlin detekt

detekt: ## Run Detekt static analysis
	./gradlew detekt

# The online audits (impostor commits, known-vulnerable actions, ref confusion) need a GitHub token: GH_TOKEN if set,
# otherwise gh's. zizmor rejects an empty token, so without one it runs only its offline audits.
zizmor: ## Audit the GitHub Actions workflows and Dependabot config with zizmor
	@command -v zizmor >/dev/null 2>&1 || { echo "ERROR: zizmor is not installed (brew install zizmor)" >&2; exit 1; }
	@token="$${GH_TOKEN:-$$(gh auth token 2>/dev/null)}"; \
	if [ -n "$$token" ]; then GH_TOKEN="$$token" zizmor .; else zizmor .; fi

# actionlint checks that the workflows are correct: expressions and their types, action inputs, runner labels and,
# through shellcheck when it is installed, every run: script. zizmor audits them for security. `go run` of a fixed
# version verifies the module against Go's checksum database. The actionlint workflow runs this target.
actionlint: ## Check the GitHub Actions workflows with actionlint (and shellcheck, if installed)
	@command -v go >/dev/null 2>&1 || { echo "ERROR: Go is not installed (brew install go)" >&2; exit 1; }
	go run github.com/rhysd/actionlint/cmd/actionlint@$(ACTIONLINT_VERSION)

# Reads the advisories each dependency's own project has published on GitHub, which GitHub's advisory database, and so
# Dependabot, the dependency review and release-check's alert check, can lack: it had none of the 37 that cover the
# Netty grpc-utils 6.1.0 brings. It runs Gradle, and so the checkout's build scripts, which is why make release runs it
# after release-review rather than inside release-check. It needs a logged-in gh.
advisories: ## Check the shipped dependencies against the advisories in their projects' own repositories
	@deps=$$(./gradlew -q shippedDependencies) || exit 1; \
	printf '%s\n' "$$deps" | python3 scripts/check-advisories.py

# Publishes what a release publishes (PUBLISHED_TARGETS_ONLY) to build/ci-m2 rather than ~/.m2, so it never shadows
# released artifacts for other local builds, and skips the javadoc jars' Dokka HTML, as a pull request's run does. Then
# the smoke-test/ consumer build resolves them from there, compiles against them for jvm and js, and runs each module on
# its own, from its Gradle module metadata and from its POM. It never falls back to Maven Central for this repository's
# own artifacts.
smoke-test: ## Publish locally (to build/ci-m2) and build and run the smoke-test consumer against it
	./gradlew publishToMavenLocal $(PUBLISHED_TARGETS_ONLY) -x dokkaGeneratePublicationHtml \
		-Dmaven.repo.local=$(CURDIR)/build/ci-m2
	./gradlew -p smoke-test smokeTest -Dmaven.repo.local=$(CURDIR)/build/ci-m2

# Runs the jobs of the CI workflows (test.yml, kdocs.yml, zizmor.yml and actionlint.yml) that this host can run, one
# after another, with the commands CI runs for a pull request, and stops at the first failure. The two workflow checks
# go first since they take seconds. The local publish and its smoke test run as `make smoke-test`. Not run: the
# Codecov upload, the native-windows job (mingwX64Test needs a Windows host), the Dependencies and Weekly workflows,
# and, on macOS, the linuxX64 tests that `build` runs on Linux. On macOS, `build` already runs the Apple tests through
# check, so the native-apple step finds them up to date. Gradle reuses up-to-date and cached task results; `make tests`
# reruns every check task.
ci: zizmor actionlint ## Run the CI jobs this host can run: workflow checks, build, publish + smoke test, coverage, KDocs
	./gradlew build
	@$(MAKE) --no-print-directory smoke-test
	./gradlew koverXmlReport
	@if [ "$$(uname -s)" = Darwin ]; then \
		echo "./gradlew macosArm64Test iosSimulatorArm64Test"; ./gradlew macosArm64Test iosSimulatorArm64Test; \
	else \
		echo "Skipping the native-apple job, which needs a macOS host"; \
	fi
	./gradlew :dokkaGenerate
	@echo "Not run locally: the native-windows job (mingwX64Test), the Codecov upload, and the Dependencies and Weekly workflows"

coverage: coverage-html coverage-xml ## Generate Kover HTML and XML reports

coverage-html: ## Generate Kover HTML coverage report
	./gradlew koverHtmlReport

coverage-xml: ## Generate Kover XML coverage report
	./gradlew koverXmlReport

coverage-log: ## Print Kover coverage summary to the build log
	./gradlew koverLog

coverage-verify: ## Run Kover coverage verification rules
	./gradlew koverVerify

coverage-open: coverage-html ## Generate and open the HTML coverage report
	open build/reports/kover/html/index.html

coverage-packages: coverage-xml ## Print per-package line/branch coverage, weakest branch coverage first
	@python3 scripts/coverage-packages.py

coverage-modules: coverage-xml ## Print per-module line/branch coverage, weakest branch coverage first
	@python3 scripts/coverage-packages.py --by-module

# PIT runs only in the modules listed in mutationModuleNames (root build.gradle.kts), and takes minutes.
mutation: ## Run PIT mutation testing (reports in <module>/build/reports/pitest)
	./gradlew pitest

abi-check: ## Check the public ABI against the committed <module>/api dumps (also part of check)
	./gradlew checkKotlinAbi

# Run on macOS: other hosts cannot compile every native target and reuse the committed klib declarations.
abi-update: ## Rewrite the <module>/api dumps after an intended public API change
	./gradlew updateKotlinAbi

# cleanTest covers the JVM modules and cleanJvmTest the KMP ones (whose jvmTest results Kover reads);
# cleanAllTests only removes the KMP aggregate test report. With the build cache on, a cleaned test task can
# still come back FROM-CACHE, so re-run coverage with --rerun-tasks.
coverage-clean: ## Clean Kover outputs and previous test results
	./gradlew cleanTest cleanJvmTest cleanAllTests
	rm -rf build/reports/kover build/kover */build/kover

refresh: ## Refresh dependencies and re-run dependencyUpdates
	./gradlew --refresh-dependencies dependencyUpdates --no-configuration-cache

tests: ## Run lint and tests (./gradlew --rerun-tasks check)
	./gradlew --rerun-tasks check

# --rerun on each test task reruns the tests on every JDK without recompiling anything.
test-jdks: ## Run the JVM tests on each JDK in TEST_JDKS (21 and 25), as the Weekly workflow does
	@for jdk in $(TEST_JDKS); do \
		echo "Running the JVM tests on JDK $$jdk"; \
		./gradlew test --rerun jvmTest --rerun -PtestJdk=$$jdk || exit 1; \
	done

tree: ## Show dependency tree (quiet)
	./gradlew -q dependencies

depends: ## Show dependency tree (verbose)
	./gradlew dependencies

# dependencyUpdates is marked incompatible with the configuration cache (configureVersions() in build.gradle.kts), so
# a run with the cache on builds an entry only to discard it, and says so. --no-configuration-cache skips the cache for
# this run instead. The root project's task merges every module's dependencies and the root build script's plugins
# into one report. configureVersions() gives it a formatter that lists only what is behind; versions-all names the
# plugin's own plain report, which also lists everything up to date.
versions: ## List the dependencies and plugins with newer versions, and any that could not be checked
	./gradlew dependencyUpdates --no-configuration-cache

versions-all: ## The plugin's full dependency report, up-to-date dependencies and plugins included
	./gradlew dependencyUpdates --no-configuration-cache --output-formatter=plain

kdocs: ## Generate Dokka HTML documentation
	./gradlew :dokkaGenerate

publish-local: _require-version ## Install to local Maven repo
	./gradlew publishToMavenLocal $(PUBLISHED_TARGETS_ONLY)

publish-local-snapshot: _require-version ## Install a -SNAPSHOT build to local Maven repo
	./gradlew -PoverrideVersion=$(VERSION)-SNAPSHOT publishToMavenLocal $(PUBLISHED_TARGETS_ONLY)

publish-snapshot: _require-version _check-gpg-env _check-maven-central-env ## Publish a -SNAPSHOT to Maven Central
	$(GPG_ENV) $(MAVEN_CENTRAL_ENV) ./gradlew $(PUBLISH_GRADLE_OPTS) -PoverrideVersion=$(VERSION)-SNAPSHOT publishToMavenCentral

# Publishes only while HEAD is RELEASE_SHA and the working tree is clean (see RELEASE_SHA).
publish-maven-central: _require-version _check-gpg-env _check-maven-central-env ## Publish and release to Maven Central
	$(call check_release_commit,nothing was published) \
	$(GPG_ENV) $(MAVEN_CENTRAL_ENV) ./gradlew $(PUBLISH_GRADLE_OPTS) publishAndReleaseToMavenCentral

# Publishes nothing: it fails unless this checkout is fit to publish VERSION. The local checks run first, then the
# network ones (the tag on GitHub, GitHub's CI checks for the commit, open Dependabot alerts, Maven Central). Every check
# is of RELEASE_SHA, which must be HEAD. A bumped file also fails if it still has the previous release's version (the
# CHANGELOG section below VERSION's) in a coordinate, a Maven <version> or llms.txt's Version line, and
# RELEASE_NOTES.md's VERSION section must link the diff from that version. A tag VERSION may already exist, here or on
# GitHub (creating the GitHub release first makes one), but only on RELEASE_SHA. And every CI check passing isn't
# enough, since with [skip ci] or a disabled workflow a lone third-party check can be the whole list: each
# RELEASE_REQUIRED_JOBS job must also have run for the commit and passed. The release must be able to fast-forward
# RELEASED_BRANCH, so that branch can have no commit the release lacks. Dependabot alerts cover every ecosystem and
# severity (the Maven ones what the artifacts bring and the build classpath, the npm ones the JS toolchain that make
# tests runs, the Actions ones the CI that vouches for the commit), but only RELEASED_BRANCH's dependencies, which are
# the last release's. So an open alert fails it unless GitHub's comparison of the two dependency graphs shows the
# release removing a vulnerable version from that manifest, and a vulnerable version the release adds fails it too, as
# Dependabot would once the release reaches RELEASED_BRANCH. Dismissing an alert that doesn't apply, with a reason, on
# GitHub takes it off the list.
release-check: _require-version _check-gpg-env _check-maven-central-env ## Fail unless this checkout is fit to publish VERSION
	@case "$(VERSION)" in *SNAPSHOT*|*-rc*|*-beta*|*-alpha*) \
		echo "ERROR: $(VERSION) is a pre-release; make release publishes final versions" >&2; exit 1;; esac
	@$(call check_release_commit,release-check verifies a clean checkout of the commit being released)
	@branch=$$(git rev-parse --abbrev-ref HEAD); [ "$$branch" = "$(RELEASE_BRANCH)" ] \
		|| { echo "ERROR: releases are cut from $(RELEASE_BRANCH), not $$branch" >&2; exit 1; }
	@git fetch -q origin $(sort $(RELEASE_BRANCH) $(RELEASED_BRANCH)) \
		&& [ "$(RELEASE_SHA)" = "$$(git rev-parse origin/$(RELEASE_BRANCH))" ] \
		|| { echo "ERROR: HEAD is not origin/$(RELEASE_BRANCH); pull or push first" >&2; exit 1; }
	@git merge-base --is-ancestor origin/$(RELEASED_BRANCH) $(RELEASE_SHA) \
		|| { echo "ERROR: origin/$(RELEASED_BRANCH) has commits HEAD lacks, so it can't fast-forward to the release;" \
			"merge it into $(RELEASE_BRANCH) first (AGENTS.md's Branches)" >&2; exit 1; }
	@grep -qE '^## \[$(VERSION_RE)\] - [0-9]{4}-[0-9]{2}-[0-9]{2}$$' CHANGELOG.md \
		|| { echo "ERROR: CHANGELOG.md has no dated '## [$(VERSION)] - YYYY-MM-DD' section" >&2; exit 1; }
	@grep -qE '^## v$(VERSION_RE) [^ ]+ [0-9]{4}-[0-9]{2}-[0-9]{2}$$' RELEASE_NOTES.md \
		|| { echo "ERROR: RELEASE_NOTES.md has no '## v$(VERSION)' section dated YYYY-MM-DD" >&2; exit 1; }
	@missing=$$(for f in $(RELEASE_VERSION_FILES); do grep -qF '$(VERSION)' "$$f" || echo "  $$f"; done); \
	[ -z "$$missing" ] || { printf 'ERROR: not bumped to $(VERSION):\n%s\n' "$$missing" >&2; exit 1; }
	@$(read_prev_release) \
	p=$$(printf '%s' "$$prev" | sed 's/\./\\./g'); \
	stale=$$(grep -nE "$(subst .,\.,$(MAVEN_GROUP)):[^:\"]+:$$p([^0-9.]|\$$)|<version>$$p</version>|^- Version: $$p\$$" \
		$(RELEASE_VERSION_FILES) | sed 's/^/  /'); \
	[ -z "$$stale" ] || { printf 'ERROR: still at the previous version, %s:\n%s\n' "$$prev" "$$stale" >&2; exit 1; }; \
	awk -v h='## v$(VERSION) ' 'index($$0, h) == 1 { f = 1; next } f && /^## / { exit } f' RELEASE_NOTES.md \
		| grep -qF "**Full Changelog**: https://github.com/pambrose/common-utils/compare/$$prev...$(VERSION)" \
		|| { echo "ERROR: RELEASE_NOTES.md's v$(VERSION) section has no **Full Changelog** link to compare/$$prev...$(VERSION)" >&2; exit 1; }
	@head='$(RELEASE_SHA)'; \
	tagged=$$(git rev-parse -q --verify "refs/tags/$(VERSION)^{commit}"); \
	[ -z "$$tagged" ] || [ "$$tagged" = "$$head" ] \
		|| { echo "ERROR: tag $(VERSION) points at another commit" >&2; exit 1; }; \
	refs=$$(git ls-remote origin "refs/tags/$(VERSION)" "refs/tags/$(VERSION)^{}") \
		|| { echo "ERROR: could not read the tags on origin" >&2; exit 1; }; \
	remote=$$(printf '%s\n' "$$refs" | tail -n 1 | cut -f 1); \
	[ -z "$$remote" ] || [ "$$remote" = "$$head" ] \
		|| { echo "ERROR: tag $(VERSION) on origin points at another commit" >&2; exit 1; }
	@runs=$$(gh api "repos/{owner}/{repo}/commits/$(RELEASE_SHA)/check-runs" --paginate \
		--jq '.check_runs[] | "\(.status) \(.conclusion) \(.name)"') \
		|| { echo "ERROR: could not read HEAD's CI checks from GitHub; is gh logged in?" >&2; exit 1; }; \
	[ -n "$$runs" ] || { echo "ERROR: no CI checks have run for HEAD" >&2; exit 1; }; \
	failed=$$(echo "$$runs" | grep -Ev '^completed (success|skipped|neutral) ' | sed 's/^/  /'); \
	[ -z "$$failed" ] || { printf 'ERROR: CI has not passed for HEAD:\n%s\n' "$$failed" >&2; exit 1; }
	@wfruns=$$(gh api "repos/{owner}/{repo}/actions/runs?head_sha=$(RELEASE_SHA)&per_page=100" \
		--jq '.workflow_runs[] | "\(.id) \(.path | sub(".*/"; ""))"') \
		|| { echo "ERROR: could not read HEAD's workflow runs from GitHub; is gh logged in?" >&2; exit 1; }; \
	jobs=$$(echo "$$wfruns" | while read -r id wf; do \
			[ -n "$$id" ] || continue; \
			gh api "repos/{owner}/{repo}/actions/runs/$$id/jobs?per_page=100" \
				--jq ".jobs[] | \"$$wf/\(.name) \(.conclusion)\"" || exit 1; \
		done) \
		|| { echo "ERROR: could not read the jobs of HEAD's workflow runs from GitHub" >&2; exit 1; }; \
	missing=$$(echo '$(RELEASE_REQUIRED_JOBS)' | tr ';' '\n' | sed 's/^ *//' | while read -r job; do \
		echo "$$jobs" | grep -qFx "$$job success" || echo "  $$job"; done); \
	[ -z "$$missing" ] || { printf 'ERROR: required CI jobs have not passed for HEAD:\n%s\n' "$$missing" >&2; exit 1; }
	@alerts=$$(gh api "repos/{owner}/{repo}/dependabot/alerts?state=open&per_page=100" --paginate \
		--jq '.[] | "\(.number) \(.dependency.package.ecosystem) \(.dependency.package.name) \(.dependency.manifest_path) \(.security_advisory.ghsa_id) \(.security_advisory.severity)"') \
		|| { echo "ERROR: could not read the open Dependabot alerts from GitHub; is gh logged in?" >&2; exit 1; }; \
	base=$$(git rev-parse origin/$(RELEASED_BRANCH)); changes=; \
	if [ "$$base" != '$(RELEASE_SHA)' ]; then \
		changes=$$(gh api "repos/{owner}/{repo}/dependency-graph/compare/$$base...$(RELEASE_SHA)" \
			--jq '.[] | select(.vulnerabilities | length > 0) | "\(.change_type) \(.ecosystem) \(.name) \(.manifest) \(.version) \(.vulnerabilities | map(.advisory_ghsa_id) | join(","))"') \
			|| { echo "ERROR: could not compare the dependency graphs of $(RELEASED_BRANCH) and HEAD on GitHub" >&2; exit 1; }; \
	fi; \
	vulnerable=$$({ printf '%s\n' "$$changes"; echo --; printf '%s\n' "$$alerts"; } | awk ' \
		$$0 == "--" { alerts = 1; next } \
		NF == 0 { next } \
		!alerts && $$1 == "added" { print "  " $$3 " " $$5 " (" $$2 "), which the release adds to " $$4 ": " $$6; next } \
		!alerts { n = split($$6, ids, ","); for (i = 1; i <= n; i++) removed[$$2 " " $$3 " " $$4 " " ids[i]] = 1; next } \
		!(($$2 " " $$3 " " $$4 " " $$5) in removed) { print "  #" $$1 " " $$2 " " $$3 ": " $$5 " (" $$6 ") in " $$4 }'); \
	[ -z "$$vulnerable" ] || { printf 'ERROR: vulnerable dependencies; fix each, or dismiss an open alert (#) that does not apply, with a reason, on GitHub:\n%s\n' "$$vulnerable" >&2; exit 1; }
	@for a in $(MAVEN_ARTIFACTS); do \
		code=$$(curl -sI -o /dev/null -w '%{http_code}' "$(MAVEN_CENTRAL_URL)/$$a/$(VERSION)/$$a-$(VERSION).pom"); \
		case "$$code" in \
			404) ;; \
			200) echo "ERROR: $(MAVEN_GROUP):$$a:$(VERSION) is already on Maven Central; bump the version" >&2; exit 1;; \
			*) echo "ERROR: could not check Maven Central for $(MAVEN_GROUP):$$a:$(VERSION) (HTTP $$code)" >&2; exit 1;; \
		esac; \
	done
	@echo "Ready to release $(VERSION) from $$(git rev-parse --short $(RELEASE_SHA))"

# Asks before make advisories and make tests run the release's code on this host, whose keychain holds the signing and
# Maven Central secrets; make release runs it after release-check. It lists every commit since the previous release
# (CHANGELOG.md's section below VERSION's, as release-check reads it) with the merged pull request it came from, and
# the RELEASE_REVIEW_PATHS files they change. A stolen GitHub token could merge a pull request of its own, so stop at a
# commit you didn't make or mean to merge. A token can also edit CHANGELOG.md and create a tag (the tag ruleset blocks
# only moving and deleting one), so the previous release must also be on Maven Central, which takes the publishing
# secrets, and its tag on RELEASED_BRANCH. A commit marked ! is not GitHub's merge of a pull request into
# RELEASE_BRANCH or RELEASED_BRANCH, verified and committed by GitHub (web-flow), so it was pushed rather than merged;
# after a hotfix, the merge of master made locally on the merge-master-into-develop branch shows as one too. Subjects
# are printed as printable ASCII, every other byte as ?, so a pull request's title can't rewrite the terminal or
# disguise itself with a C1 control, a bidirectional override or a zero-width character, and the count after the list
# shows if a line went missing. This runs from the checkout's own Makefile, which those commits
# could have changed as well, so a make release that never stops here is a reason to stop too.
release-review: _require-version ## List the commits since the last release and ask before make release runs them
	@$(read_prev_release) \
	code=$$(curl -sI -o /dev/null -w '%{http_code}' "$(MAVEN_CENTRAL_URL)/core-utils/$$prev/core-utils-$$prev.pom"); \
	[ "$$code" = 200 ] || { echo "ERROR: $$prev, the release before $(VERSION) in CHANGELOG.md, is not on Maven Central (HTTP $$code)" >&2; exit 1; }; \
	git fetch -q origin $(RELEASED_BRANCH) "refs/tags/$$prev:refs/tags/$$prev" 2>/dev/null; \
	base=$$(git rev-parse -q --verify "refs/tags/$$prev^{commit}") \
		|| { echo "ERROR: there is no tag $$prev, the previous release" >&2; exit 1; }; \
	git merge-base --is-ancestor "$$base" origin/$(RELEASED_BRANCH) \
		|| { echo "ERROR: tag $$prev is not on origin/$(RELEASED_BRANCH), so it is not the previous release" >&2; exit 1; }; \
	git merge-base --is-ancestor "$$base" '$(RELEASE_SHA)' \
		|| { echo "ERROR: $(RELEASE_SHA) doesn't descend from tag $$prev, the previous release" >&2; exit 1; }; \
	merged=$$(gh api "repos/{owner}/{repo}/compare/$$base...$(RELEASE_SHA)?per_page=100" --paginate \
		--jq '.commits[] | select(.commit.verification.verified and .committer.login == "web-flow") | .sha') \
		|| { echo "ERROR: could not compare $$prev with HEAD on GitHub; is gh logged in?" >&2; exit 1; }; \
	echo "make advisories and make tests run these on this host next. The commits since $$prev ($$(git log -1 --format='%h, %cs' "$$base")), the previous release:"; \
	count=0; \
	for sha in $$(git rev-list --reverse "$$base..$(RELEASE_SHA)"); do \
		count=$$((count + 1)); \
		pr=$$(gh api "repos/{owner}/{repo}/commits/$$sha/pulls" \
			--jq "map(select(.merged_at != null and .merge_commit_sha == \"$$sha\" and (.base.ref == \"$(RELEASE_BRANCH)\" or .base.ref == \"$(RELEASED_BRANCH)\"))) | first | if . == null then \"\" else \"#\(.number) by \(.user.login) into \(.base.ref)\" end") \
			|| { echo "ERROR: could not read the pull request of $$sha from GitHub" >&2; exit 1; }; \
		flags=; \
		[ -n "$$pr" ] || flags="not a pull request's merge"; \
		printf '%s\n' "$$merged" | grep -qFx "$$sha" || flags="$${flags:+$$flags; }not committed and signed by GitHub"; \
		subject=$$(git log -1 --format=%s "$$sha" | LC_ALL=C tr -c ' -~\n' '?' | sed 's/ (#[0-9]*)$$//'); \
		short=$$(git rev-parse --short "$$sha"); \
		if [ -n "$$flags" ]; then printf '! %s [%s] %s\n' "$$short" "$$flags" "$$subject"; \
		else printf '  %s [%s] %s\n' "$$short" "$$pr" "$$subject"; fi; \
	done; \
	echo "$$count commits"; \
	files=$$(git diff --stat=110 "$$base..$(RELEASE_SHA)" -- $(RELEASE_REVIEW_PATHS)); \
	echo; echo "The build and CI files they change (read one with: git diff $$prev..HEAD -- <file>):"; \
	if [ -n "$$files" ]; then printf '%s\n' "$$files" | sed 's/^/ /'; else echo "  none"; fi; \
	echo "Every file:$$(git diff --shortstat "$$base..$(RELEASE_SHA)")"; \
	echo; echo "make tests reads no keychain entry, and make advisories only gh's token, so deny any other keychain prompt while they run."; \
	printf 'Did you make, or mean to merge, every commit above? [y/N] ' && read ans && [ "$$ans" = "y" ] \
		|| { echo "Stopped before make advisories; nothing was built or published."; exit 1; }

_confirm-release:
	@echo "About to publish $(VERSION) from $$(git rev-parse --short $(RELEASE_SHA)) to Maven Central. A Maven Central release can't be removed."
	@echo "  $(MAVEN_GROUP):<artifact>:$(VERSION) for these artifacts:"
	@echo "$(MAVEN_ARTIFACTS)" | fold -s -w 100 | sed 's/^/    /'
	@printf 'Continue? [y/N] ' && read ans && [ "$$ans" = "y" ] || { echo "Nothing published."; exit 1; }

# Each step runs only if the one before it passed, so nothing is published until the checkout passes release-check and
# make tests, which reruns every check task (lint, ABI, the tests of this host's targets and the coverage floors).
# make advisories and make tests run only once release-review has shown what changed since the previous release and
# you've said yes. Every
# step inherits this run's exported RELEASE_SHA, so publishing, tagging and promoting stop if HEAD has moved off the
# commit release-check verified, or the working tree has changed, since. release-tag then tags that commit as VERSION
# and pushes the tag, if a GitHub release created first hasn't already, and release-promote fast-forwards master to
# it. The GitHub release, when there is none yet, is printed as the next step. After a partial release, finish with
# the remaining targets: release-check refuses a version already published.
release: ## Gate, test, then publish VERSION to Maven Central (asks first), tag it and fast-forward master to it
	$(MAKE) release-check
	@$(MAKE) --no-print-directory release-review
	$(MAKE) advisories
	$(MAKE) tests
	@$(MAKE) --no-print-directory _confirm-release
	$(MAKE) publish-maven-central
	$(MAKE) release-tag
	$(MAKE) release-promote
	@prev=$$(git describe --tags --abbrev=0 HEAD^ 2>/dev/null); \
	echo; \
	echo "Published $(VERSION) to Maven Central. It can take 10-30 minutes to appear under $(MAVEN_CENTRAL_URL)."; \
	if gh release view "$(VERSION)" >/dev/null 2>&1; then \
		echo "The GitHub release $(VERSION) already exists."; \
	else \
		echo "Next: create the GitHub release (tag $(VERSION), title v$(VERSION)) from RELEASE_NOTES.md's v$(VERSION) section,"; \
		echo "ending with **Full Changelog**: https://github.com/pambrose/common-utils/compare/$$prev...$(VERSION)"; \
		echo "  gh release create $(VERSION) --verify-tag --title v$(VERSION) --notes-file <notes>"; \
	fi

# Tags RELEASE_SHA, which must be HEAD in a clean working tree, as VERSION, as the earlier releases' lightweight tags
# are, and pushes the tag. make release runs it once VERSION is published. It first fetches the tag from GitHub, where
# creating the GitHub release first makes it; a tag already on the commit is pushed again, which changes nothing, and
# one on another commit fails, as release-check does.
release-tag: _require-version ## Tag HEAD as VERSION and push the tag (make release runs it after publishing)
	@$(call check_release_commit,nothing was tagged) \
	git fetch -q origin "refs/tags/$(VERSION):refs/tags/$(VERSION)" 2>/dev/null; \
	tagged=$$(git rev-parse -q --verify "refs/tags/$(VERSION)^{commit}"); \
	if [ -z "$$tagged" ]; then \
		git tag "$(VERSION)" "$(RELEASE_SHA)" || exit 1; \
	elif [ "$$tagged" != "$(RELEASE_SHA)" ]; then \
		echo "ERROR: tag $(VERSION) points at another commit" >&2; exit 1; \
	fi; \
	git push --quiet origin "refs/tags/$(VERSION)" \
		&& echo "Tagged $$(git rev-parse --short $(RELEASE_SHA)) as $(VERSION) and pushed the tag"

# Fast-forwards RELEASED_BRANCH, the default branch GitHub shows visitors, to the release once it's published and
# tagged: the KDocs workflow then deploys the release's KDocs, and Dependabot's alerts and configuration follow it. The
# push is never forced, so a branch that moved since release-check is refused, not overwritten; master's branch
# protection lets only an admin push to it. A hotfix, released from master, has nothing to push.
release-promote: _require-version ## Fast-forward master to the release (make release runs it after tagging)
	@$(call check_release_commit,nothing was pushed) \
	tagged=$$(git rev-parse -q --verify "refs/tags/$(VERSION)^{commit}"); \
	[ "$$tagged" = "$(RELEASE_SHA)" ] \
		|| { echo "ERROR: $$(git rev-parse --short $(RELEASE_SHA)) isn't tagged $(VERSION); make release-tag tags it" >&2; exit 1; }; \
	git push --quiet origin "$(RELEASE_SHA):refs/heads/$(RELEASED_BRANCH)" \
		&& echo "Fast-forwarded $(RELEASED_BRANCH) to $$(git rev-parse --short $(RELEASE_SHA)), the $(VERSION) release"

# Gradle's documented upgrade procedure: the first run rewrites
# gradle-wrapper.properties using the *old* wrapper jar; the second run
# regenerates the wrapper itself with the new version. Both pass the
# distribution's published SHA-256, so distributionSha256Sum is kept and the
# wrapper verifies every download.
upgrade-wrapper: _require-gradle-version ## Re-run the Gradle wrapper task at the pinned version
	@sum="$$(curl -fsSL https://services.gradle.org/distributions/gradle-$(GRADLE_VERSION)-bin.zip.sha256)" \
		|| { echo "ERROR: Could not fetch the SHA-256 for gradle $(GRADLE_VERSION)" >&2; exit 1; }; \
	./gradlew wrapper --gradle-version=$(GRADLE_VERSION) --distribution-type=bin --gradle-distribution-sha256-sum=$$sum && \
	./gradlew wrapper --gradle-version=$(GRADLE_VERSION) --distribution-type=bin --gradle-distribution-sha256-sum=$$sum

# Fails, naming the keychain entry, when the signing key's passphrase is missing: the signing key must have one. It reads
# no secret (keychain_has), so it raises no keychain prompt; GPG_ENV fails on an empty passphrase when the publish
# reads it.
_check-gpg-env:
	@if [ -z "$$GPG_SIGNING_KEY_ID" ]; then \
		echo "ERROR: GPG_SIGNING_KEY_ID is not set" >&2; exit 1; \
	fi
	@if ! gpg --list-secret-keys "$$GPG_SIGNING_KEY_ID" >/dev/null 2>&1; then \
		echo "ERROR: no GPG secret key found for GPG_SIGNING_KEY_ID=$$GPG_SIGNING_KEY_ID" >&2; exit 1; \
	fi
	@if ! $(call keychain_has,gpg-signing,gradle-signing-password); then \
		echo "ERROR: keychain entry 'gradle-signing-password' (account 'gpg-signing') is missing; add it with: security add-generic-password -a gpg-signing -s gradle-signing-password -U -w" >&2; \
		exit 1; \
	fi

# Fails, naming the keychain entry, when either of Maven Central's credentials is missing. Like _check-gpg-env, it reads
# no secret; MAVEN_CENTRAL_ENV fails on an empty one when the publish reads it.
_check-maven-central-env:
	@for entry in maven-central-username maven-central-password; do \
		if ! $(call keychain_has,maven-central,$$entry); then \
			echo "ERROR: keychain entry '$$entry' (account 'maven-central') is missing; add it with: security add-generic-password -a maven-central -s $$entry -U -w" >&2; \
			exit 1; \
		fi; \
	done

_require-version:
	@[ -n "$(VERSION)" ] || { echo "ERROR: Could not determine project version from gradle.properties" >&2; exit 1; }

_require-gradle-version:
	@[ -n "$(GRADLE_VERSION)" ] || { echo "ERROR: Could not determine gradle version from gradle/libs.versions.toml" >&2; exit 1; }
