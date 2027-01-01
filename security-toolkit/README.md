ESA NMF Security Toolkit
========================

Security projects for the NanoSat MO Framework.

### Layout

* `vulnerability-tests/` — the tests for the vulnerabilities in
  [SECURITY_ADVISORIES.md](SECURITY_ADVISORIES.md). Each test drives the vulnerable component and
  asserts that the fix is in place; a test for a vulnerability that is still open fails until it is
  fixed.
* `app-privilege-probe/` — a benign NMF app that reports the privileges the Supervisor gave it. A
  test installs and runs it through the real Supervisor to check that app isolation confines it.
* `app-directory-probe/` — a benign NMF app that tries to take over the Supervisor's entry in the
  Directory service, packaged both as `directory-probe` and as `nanosat-mo-supervisor`. A test
  installs and runs each package through the real Supervisor and checks that ground still reaches it.
* `app-dos/` — a benign NMF app that runs one bounded load, chosen by a file in its working
  directory, then stops.
* `dos-tests/` — the denial-of-service tests, which use `app-dos` (see below).
* `spotbugs/` — the check of the code with SpotBugs and Find Security Bugs (see below).
* Further projects will be added, such as a malicious app used to exercise the framework's
  defences.

### Vulnerability tests

Each test is named after the advisory it covers (for example `Nmf2026001Test`). A test exercises the
component either in a container (for a network-facing component, so a still-vulnerable version can be
run without putting the host at risk) or in-process (for a self-contained check whose payload is
fully under the test's control). The probes are benign: they detect a weakness without exploiting
it. See [SECURITY_ADVISORIES.md](SECURITY_ADVISORIES.md) for the vulnerabilities themselves.

### Denial-of-service tests

An app that misbehaves, by a bug or on purpose, must not stop the Supervisor from serving the others.
Each test has the real Supervisor install and run `app-dos` with one load, and measures the Supervisor
before, during and after it.

| Load | What is checked |
|---|---|
| The app calls a service without the permission for it, 5,000 times | It leaves two records at most |
| The app adds its own Directory entry again, 5,000 times | The Archive does not grow |
| The app prints 100,000 lines | Its log stays below its maximum size |
| The app prints a line of 20 MB | What it prints after that line is still in its log |

In all of them, the calls from ground must be answered, and the Supervisor must not run out of memory
with a heap of 64 MB.
CI runs them together with the security tests, in a job of their own.

#### Planned cases

The loads above are the cases 1 to 3 of `DenialOfServiceTest`.
Four more cases are planned for version 6.1, and have no test yet:

| Case | Load | What must hold |
|---|---|---|
| 4 | Many connections, and many requests without waiting for the answers | The calls from ground are still answered within a time limit |
| 5 | Updates that are published faster than a subscriber reads them | The other subscribers still get theirs, such as the heartbeat |
| 6 | Requests for a large part of the Archive | The Supervisor does not run out of memory |
| 7 | Many processes and threads, and all the memory and processor time that the App can get | The Supervisor and the other Apps keep working |

The load of the cases 4 to 6 can also come from a client on ground.
It must not stop the Supervisor from serving the other clients and the Apps.
No test checks yet that a second App keeps working, and these cases need that as well.

Where to start:

* Cases 4 and 5: the queues of the MAL for received messages and for messages to send, in mo-services-java.
* Case 6: `retrieve`, `query` and `count` in `ArchiveProviderServiceImpl`, which load all the objects that match before they answer.
  There is only a maximum if the caller sends a `PaginationFilter`.
* Case 7: Docker limits the processes and the memory of an App, and its processor time only if `esa.mo.nmf.packagemanager.docker.cpus` is set.
  The other isolation modes have none of these limits.

To add a case, add its load to `DosLoadApp` and its test to `DenialOfServiceTest`.
Run the test before you change anything else, as it shows if a fix is needed.

### Static analysis

Two free tools look for security weaknesses in the code without running it:

| Tool | When | What it checks |
|---|---|---|
| CodeQL | Each push to `master` and to a protected branch, and once a week | The source code |
| [SpotBugs](https://spotbugs.github.io/) with [Find Security Bugs](https://find-sec-bugs.github.io/) | Each push, as a job of "NMF Security" | The compiled code, without tests and generated APIs |

Both show their warnings on GitHub in the tab "Security", under "Code scanning", to the people with write access.
A warning is not always a weakness: after a check, it is either fixed, or dismissed there with a reason.
Warnings do not make the CI fail.

`spotbugs/filter.xml` selects the rules, and `spotbugs/pom.xml` has the versions of both tools.
To run SpotBugs, from the repository root:

```
mvn -DskipTests install
mvn dependency:build-classpath -DincludeScope=compile -Dmdep.outputFile=target/spotbugs-classpath.txt
mvn -f security-toolkit/spotbugs/pom.xml dependency:copy-dependencies -DoutputDirectory=target/lib
python3 security-toolkit/spotbugs/run_spotbugs.py
```

The result is in `security-toolkit/spotbugs/target/spotbugs.sarif`.

### Requirements

* JDK 21
* Python 3, for SpotBugs only
* A running Docker daemon for the container tests ([Testcontainers](https://java.testcontainers.org/))

### Running

The container tests need some artifacts built first; each one skips (rather than fails) if its
prerequisites are missing. From the repository root:

```
mvn -DskipTests install
mvn -DskipTests -Passembly-with-dependencies -pl nmf-mission-simulator-orekit/cubesat-spacecraft-simulator,sdk/cli-tool install
mvn -DskipTests -f security-toolkit/pom.xml -pl app-privilege-probe,app-dos package
mvn -DskipTests -pl nmf-mission-barebone/barebone-space-filesystem package -Pgenerate-filesystem -Dgenerate-filesystem.appsIsolation=linux-userspace
mvn test -f security-toolkit/pom.xml
```

The exact steps CI runs are in [`.github/workflows/security.yml`](../.github/workflows/security.yml).
