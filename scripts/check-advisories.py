#!/usr/bin/env python3
"""Check the dependencies a release ships against their own projects' security advisories.

Reads "<module> <group>:<artifact>:<version>" lines, as `./gradlew -q shippedDependencies` prints them,
from standard input (`make advisories` runs both). For each group it asks GitHub for the advisories the
project published in its own repository. GitHub's advisory database, which Dependabot, dependency
review and `make release-check`'s alert checks read, can lack those for weeks or altogether. It checks
Maven libraries only: npm packages, such as the ws that Ktor brings the js artifacts' users, are not listed.

Exits with 1, listing each match, when a version is affected, and with 2 when the check itself could not
be done: a group missing from REPOSITORIES, or an advisory listing that GitHub did not return.
"""

import json
import operator
import re
import subprocess
import sys
from collections import defaultdict
from concurrent.futures import ThreadPoolExecutor
from itertools import chain

# The GitHub repositories whose advisories cover each group, or none when the project has no repository
# there that could publish any. A group that is missing stops the check, so a new dependency gets an entry.
REPOSITORIES = {
    "at.yawk.lz4": ["yawkat/lz4-java"],
    "ch.obermuhlner": ["eobermuhlner/java-scriptengine"],
    "com.charleskorn.kaml": ["charleskorn/kaml"],
    "com.fasterxml.jackson": ["FasterXML/jackson-bom"],
    "com.fasterxml.jackson.core": [
        "FasterXML/jackson-annotations",
        "FasterXML/jackson-core",
        "FasterXML/jackson-databind",
    ],
    "com.fasterxml.jackson.datatype": ["FasterXML/jackson-modules-java8"],
    "com.google.android": [],
    "com.google.code.findbugs": ["findbugsproject/findbugs"],
    "com.google.code.gson": ["google/gson"],
    "com.google.errorprone": ["google/error-prone"],
    "com.google.guava": ["google/guava"],
    "com.google.j2objc": ["google/j2objc"],
    "com.helger": [],
    "com.resend": ["resend/resend-java"],
    "com.squareup.okhttp3": ["square/okhttp"],
    "com.squareup.okio": ["square/okio"],
    "com.typesafe": ["lightbend/config"],
    "io.dropwizard.metrics": ["dropwizard/metrics"],
    "io.github.oshai": ["oshai/kotlin-logging"],
    "io.grpc": ["grpc/grpc-java"],
    "io.ktor": ["ktorio/ktor"],
    "io.netty": ["netty/netty", "netty/netty-tcnative"],
    "io.opentelemetry": ["open-telemetry/opentelemetry-java"],
    "io.perfmark": ["perfmark/perfmark"],
    "io.prometheus": ["prometheus/client_java"],
    "io.zipkin.brave": ["openzipkin/brave"],
    "io.zipkin.reporter2": ["openzipkin/zipkin-reporter-java"],
    "io.zipkin.zipkin2": ["openzipkin/zipkin"],
    "it.krzeminski": ["krzema12/snakeyaml-engine-kmp"],
    "jakarta.servlet": ["jakartaee/servlet"],
    "joda-time": ["JodaOrg/joda-time"],
    "net.thauvin.erik.urlencoder": ["ethauvin/urlencoder"],
    "org.apache.commons": ["apache/commons-pool"],
    "org.codehaus.mojo": ["mojohaus/animal-sniffer"],
    "org.eclipse.jetty": ["jetty/jetty.project"],
    "org.eclipse.jetty.ee11": ["jetty/jetty.project"],
    "org.freemarker": ["apache/freemarker"],
    "org.jetbrains": ["JetBrains/java-annotations"],
    "org.jetbrains.exposed": ["JetBrains/Exposed"],
    "org.jetbrains.kotlin": ["JetBrains/kotlin"],
    "org.jetbrains.kotlinx": [
        "Kotlin/kotlinx-datetime",
        "Kotlin/kotlinx-io",
        "Kotlin/kotlinx.coroutines",
        "Kotlin/kotlinx.html",
        "Kotlin/kotlinx.serialization",
    ],
    "org.json": ["stleary/JSON-java"],
    "org.jspecify": ["jspecify/jspecify"],
    "org.python": ["jython/jython"],
    "org.slf4j": ["qos-ch/slf4j"],
    "redis.clients": ["redis/jedis"],
    "redis.clients.authentication": ["redis/jvm-redis-authx-entraid"],
}

# Advisories that match a shipped version but do not apply, as {GHSA id: reason}.
IGNORED = {}

DEPENDENCY = re.compile(r"^(\S+) ([^:\s]+):([^:\s]+):([^:\s]+)$")
# One bound of a range. The operator is required and the version can't be a wildcard or a span: a bare "3.0.0", a
# "12.1.x" and a "12.1.0-12.1.16" all stand for more versions than the one they start with, so they are left unread.
BOUND = re.compile(r"^(<=|>=|<|>|=)\s*(\d+(?:\.\d+)*(?:[.-]*(?![xX]\b)[A-Za-z][\w.-]*)?)$")
COMPARISONS = {"<": operator.lt, "<=": operator.le, ">": operator.gt, ">=": operator.ge, "=": operator.eq}


def number(version):
    """The leading numeric part of a version, padded so that 4.2 equals 4.2.0: qualifiers are ignored."""
    parts = [int(p) for p in re.match(r"\d+(?:\.\d+)*", version).group().split(".")]
    return tuple(parts + [0] * (6 - len(parts)))


def read_range(text):
    """The (operator, version) bounds of a range such as ">= 4.2.0, < 4.2.22", or None when text is anything else.

    Maintainers type the ranges by hand. Two upper bounds ("<= 4.2.12, <= 4.1.132") mean one per release
    line, which only a reader can tell apart, so nothing but one bound or a lower and an upper one is read.
    """
    matches = [BOUND.match(part.strip()) for part in text.split(",")]
    if not all(matches):
        return None
    bounds = [(match.group(1), number(match.group(2))) for match in matches]
    directions = sorted(comparison[0] for comparison, _ in bounds)
    return bounds if len(bounds) == 1 or directions == ["<", ">"] else None


def fixed(mine, lowest, vulnerability):
    """Whether the newest patched version is at or below mine. One below lowest is a typo, and counts for nothing."""
    patched = map(number, re.findall(r"\d+(?:\.\d+)+", vulnerability.get("patched_versions") or ""))
    newest = max(patched, default=None)
    return newest is not None and lowest <= newest <= mine


def affected(version, vulnerability):
    """Whether version is affected, erring on the side of saying so when the advisory can't be read.

    The patched version, which is typed by hand too, decides only what the range leaves open: a range with no upper
    bound, or one that can't be read.
    """
    mine = number(version)
    bounds = read_range(vulnerability.get("vulnerable_version_range") or "")
    if bounds is None:
        return not fixed(mine, number("0"), vulnerability)
    if not all(COMPARISONS[comparison](mine, bound) for comparison, bound in bounds):
        return False
    only_lower = all(comparison in (">", ">=") for comparison, _ in bounds)
    return not (only_lower and fixed(mine, bounds[0][1], vulnerability))


def names(vulnerability, group, artifact):
    """Whether the advisory names this artifact, or names none.

    Some list several artifacts, some leave out the group, and Jetty has typed org.eclipse.jetty.server for
    org.eclipse.jetty, so a group matches one that it starts with or that starts with it. Another one is another
    library: Jackson 3's tools.jackson.core is not com.fasterxml.jackson.core. A multiplatform library's JVM artifact
    ends with -jvm, which advisories leave out.
    """
    package = vulnerability.get("package") or {}
    listed = [name.strip() for name in (package.get("name") or "").split(",") if name.strip()]
    for name in listed:
        other, _, named = name.rpartition(":")
        same_group = group.startswith(other) or other.startswith(group)
        if same_group and named.removesuffix("-jvm") == artifact.removesuffix("-jvm"):
            return True
    return not listed


def advisories(repository):
    """The advisories published in repository, or None, with a message, when GitHub doesn't return them."""
    path = f"repos/{repository}/security-advisories?state=published&per_page=100"
    result = subprocess.run(["gh", "api", path, "--paginate"], capture_output=True, text=True, check=False)
    if result.returncode != 0:
        print(f"ERROR: could not read the advisories of {repository}: {result.stderr.strip()}", file=sys.stderr)
        return None
    return json.loads(result.stdout)


def read_dependencies(lines):
    """Map (group, artifact, version) to the modules that ship it."""
    shipped = defaultdict(set)
    for line in lines:
        match = DEPENDENCY.match(line.strip())
        if match:
            module, *coordinates = match.groups()
            shipped[tuple(coordinates)].add(module)
    return shipped


def covers(advisory, group, artifact, version):
    """Whether the advisory applies to this version of the artifact."""
    return advisory["ghsa_id"] not in IGNORED and any(
        names(vulnerability, group, artifact) and affected(version, vulnerability)
        for vulnerability in advisory["vulnerabilities"]
    )


def find_affected(shipped, published):
    """Yield (advisory, coordinates, modules) for every advisory that covers a shipped version."""
    for (group, artifact, version), modules in sorted(shipped.items()):
        for advisory in chain.from_iterable(published[repository] for repository in REPOSITORIES[group]):
            if covers(advisory, group, artifact, version):
                yield advisory, f"{group}:{artifact}:{version}", sorted(modules)


def main():
    shipped = read_dependencies(sys.stdin)
    if not shipped:
        print("ERROR: no dependencies on standard input; run `make advisories`", file=sys.stderr)
        return 2
    unknown = sorted({group for group, _, _ in shipped} - REPOSITORIES.keys())
    if unknown:
        print(f"ERROR: add these groups to REPOSITORIES in {sys.argv[0]}: {', '.join(unknown)}", file=sys.stderr)
        return 2

    repositories = sorted({r for group, _, _ in shipped for r in REPOSITORIES[group]})
    with ThreadPoolExecutor(max_workers=8) as executor:
        published = dict(zip(repositories, executor.map(advisories, repositories)))
    if None in published.values():
        return 2

    found = list(find_affected(shipped, published))
    for advisory, coordinates, modules in found:
        print(f"  {coordinates}: {advisory['ghsa_id']} ({advisory['severity']}) {advisory['summary']}")
        print(f"    {advisory['html_url']} [{', '.join(modules)}]")
    # The number read shows that GitHub returned the listings, and not empty ones.
    read = sum(map(len, published.values()))
    total = f"{len(shipped)} Maven dependencies against {read} advisories from {len(repositories)} repositories"
    print(f"Checked {total}: {len({a['ghsa_id'] for a, _, _ in found}) or 'no'} advisories apply")
    return 1 if found else 0


if __name__ == "__main__":
    sys.exit(main())
