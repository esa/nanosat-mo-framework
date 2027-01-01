# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Project Overview

The NanoSat MO Framework (NMF) is a software framework for small satellites based on CCSDS Mission Operations (MO) services.
On board, a Supervisor installs, starts, stops and updates Apps, and gives them access to the payloads.
Apps have specific Parameters, Actions and Alerts that can be monitored and controlled from ground.
This repository is the Java implementation of the NMF.

- **Version**: 6.1-SNAPSHOT (`int.esa.nmf` group ID).
  `master` holds the latest release, and the next version is developed on the branch `v6.1`.
- **Java**: 21 or later. The tests use JUnit 4.
- **MO**: the parent POM, the MAL (transport and encoding) and the generator of the service APIs are from
  [mo-services-java](https://github.com/esa/mo-services-java), in the version of the `<parent>` in `pom.xml`.
  Read their sources there, at the tag of that version, such as `release-15.1`.
- **Documentation**: `docs/source/`, shown on https://nanosat-mo-framework.github.io/sphinx-docs/index.html
- **License**: ESA-PL Weak Copyleft v2.4

## Build and Test

```bash
# Full build with the unit tests (about a minute on a fast PC); it has no warnings, and must stay like that.
# After the first build, -o (offline) saves the search for newer snapshots.
mvn clean install

# Single module, and single test class
mvn install -pl core/nmf-core
mvn test -pl core/nmf-core -Dtest=PeriodicTasksTest

# Fat JAR of a single module
mvn install -P assembly-with-dependencies -pl sdk/cli-tool

# Testbed, after mvn install of the changed modules
mvn test -f testbeds/testbed-area-mc/pom.xml

# The testbeds e2e, example-apps and nmf-packages need this first: it installs the Apps and classes that they use
mvn install -DskipTests -f testbeds/pom.xml -pl testbed-e2e -am
```

After something was removed or renamed, check with `mvn clean install`: old class files can hide compile errors.

Slow and end-to-end tests are in `testbeds/` and `security-toolkit/`, which are not part of the root build.
They use the JARs in `~/.m2`, so without `mvn install` they test the old code.

| Project | What it tests | Minutes |
| --- | --- | --- |
| `testbed-area-com`, `-mc`, `-sm` | The services of the area, with provider and consumer in one process | 1 each |
| `testbed-e2e` | The Supervisor with real Apps: lifecycle, bootloader, NMF updates, access control, App chaining, MCP adapter | 3 |
| `testbed-example-apps` | The example Apps under the Supervisor | 3 |
| `testbed-nmf-packages` | Install, update, rollback and uninstall of NMF Packages, and the package deltas | 1 |
| `testbed-performance` | The speed of the Archive and of the CLI | 1 |
| `testbed-simulator` | The spacecraft simulator, as its clients see it | 1 |
| `security-toolkit` | The security advisories, access control, App isolation and Denial of Service (needs Docker) | 8 |

- Run one at a time: their Supervisors share `~/.nmf-apps`.
- **A security test whose packages are missing is skipped, not failed**, and `mvn clean` deletes these packages.
  Build them as described in [its README](security-toolkit/README.md#running), and check the number of skipped tests.
- Tests of the App isolation are also skipped, without bubblewrap or without Docker and its image `eclipse-temurin:21-jre`.
- The tests of `testbed-e2e` share one generated filesystem: a test that changes it must restore it.
- CI runs all of them: `testbeds.yml` with JDK 21 and 25, and `security.yml` with JDK 21.
- `security.yml` also runs SpotBugs (`security-toolkit/spotbugs/`). Its warnings, and those of CodeQL, are under "Code scanning" on GitHub, and do not make the CI fail.

## Where to Find Things

Search with `git grep`: the `target/` folders have copies of many files.

```
core/
  mo-services-xml/          # CCSDS MO XML service definitions (source of truth for the APIs)
  mo-services-apis/         # APIs generated from them: api-nmf-com, api-nmf-mc, api-nmf-sm, api-nmf-platform
  nmf-core/                 # The framework: key composites, all services, access control, NMF Packages
  nmf-package-delta/        # Deltas of NMF Packages (beta); see its README
  nmf-package-maven-plugin/ # Maven plugin: builds the .nmfpack files
  nmf-linux-maven-plugin/   # Maven plugin: generates the filesystem of a spacecraft, and holds the bootloader script
  nmf-core-package/         # Packages the NMF core baseline as an NMF Package
nmf-mission-barebone/         # Minimal mission without hardware, used by most of the testbeds
nmf-mission-simulator-lite/   # Simulator with an analytic orbit
nmf-mission-simulator-orekit/ # Simulator with orbit, attitude and payload models, used by the playground
nmf-mission-raspberry-pi/     # Mission for the Raspberry Pi
nmf-mission-swarms/           # Constellation Management Tool, and the Ground MO Proxy of a constellation
sdk/
  consumer-test-tool/       # GUI tool for consuming all NMF services (CTT)
  cli-tool/                 # CLI interface to NMF
  mcp-adapter/              # MCP server exposing NMF providers to AI assistants (prototype)
  examples-apps/            # Space app examples; blank/ is a template
  examples-ground/          # Ground app examples
  monolithic-provider/      # Example of a provider in a single process
  sdk-playground-environment/ # Generates a runnable NMF filesystem, and has the run scripts
celestia/                   # Celestia visualisation of the simulated spacecraft (container + add-on)
testbeds/                   # Slow and end-to-end tests
security-toolkit/           # Security tests and SECURITY_ADVISORIES.md
docs/                       # Sphinx documentation (reStructuredText)
```

Paths without a module are in `core/nmf-core/src/main/java/esa/mo/`:

| Topic | Code | Page in `docs/source/` |
| --- | --- | --- |
| Services of an area (`com`, `mc`, `sm`, `platform`) | `<Service>ProviderServiceImpl` in `<area>/impl/provider/`, `<Service>ConsumerServiceImpl` in `<area>/impl/consumer/` | `reference/services.rst` |
| Archive | `com/impl/archive/` | `development-app/storage.rst` |
| API for Apps, and the key composites | `nmf/`, `nmf/composites/` | `development-app/` |
| Start, stop and isolation of Apps | `sm/impl/provider/AppsLauncherManager*` | `concepts/lifecycle.rst`, `development-mission/app-isolation.rst` |
| Start script and settings files of an App | `nmf/nmfpackage/utils/AuxFilesGenerator` | `concepts/packages.rst` |
| NMF Packages | `nmf/nmfpackage/`, `core/nmf-package-maven-plugin/` | `concepts/packages.rst`, `development-app/packaging.rst` |
| Permissions and credentials | `nmf/accesscontrol/` | `development-app/permissions.rst` |
| Parameters and actions of the Supervisor | `nmf/mcadapters/` | `development-mission/supervisor.rst` |
| Stored configuration of the services | `reconfigurable/` | |
| Bootloader and filesystem | `core/nmf-linux-maven-plugin/` (script: `src/main/resources/start_supervisor.sh`) | `development-mission/filesystem.rst` |
| Simulator | `nmf-mission-simulator-orekit/`: `cubesat-spacecraft-simulator/`, and its Platform services in `platform-services-impl/` | `tooling/simulator.rst` |
| CLI | `sdk/cli-tool/`: `<area>/<Service>Commands` | `tooling/cli.rst` |
| CTT | `sdk/consumer-test-tool/`: `services/<area>/<Service>ConsumerPanel` and `<Service>TablePanel` | `tooling/ctt.rst` |

The generated classes are in `core/mo-services-apis/*/target/generated-sources/` after a build:

- `org.ccsds.moims.mo.<area>.structures` has all the data types of an area; the packages of its services have none.
- `org.ccsds.moims.mo.<area>.<service>` has `<Service>ServiceInfo` (with the COM object types),
  `provider.<Service>InheritanceSkeleton`, `consumer.<Service>Stub` and `consumer.<Service>Adapter`.

## What Older Versions Had

Much of the public information about the NMF is about older versions. These do not exist any more:

- The modules `nmf-composites`, `nmf-services-impl` and `nmf-package-lib`: all are in `nmf-core` now.
- The packages `esa.mo.nmf.nanosatmoconnector`, `nanosatmosupervisor`, `groundmoadapter` and `spacemoadapter`:
  their classes are in `esa.mo.nmf.composites`.
- The Common area (Directory and Login are in the COM area), and the services Event, ActivityTracking, Configuration, Conversion and Group.
- The source link of COM objects, and the identities of the M&C objects.

## Architecture

The Supervisor and each App are separate processes, and talk to each other and to ground through the MAL (`maltcp` by default).
Each of them has its own COM and MC services, with its own Archive.
An App must also start and stay up without a Supervisor.

| Class | Role |
|---|---|
| `NMFInterface` | Core interface for NMF providers; exposes `getCOMServices()`, `getMCServices()`, `getPlatformServices()` |
| `NanoSatMOConnectorImpl` | Space app connector: COM services, MC services and Heartbeat. Consumes Platform services and the AppsLauncher service from the Supervisor. |
| `NanoSatMOSupervisor` | Satellite supervisor: the same services, plus AppsLauncher, PackageManagement and CommandExecutor. Each mission extends it, and provides the Platform services in `initPlatformServices`. |
| `NanoSatMOMonolithic` | Provider in a single process. **Not an NMF App**: used for standalone demos and tests, without a Supervisor. |
| `SpaceMOAdapterImpl` | Consumer of another provider, for the space side |
| `GroundMOAdapterImpl` | Consumer of a provider, for the ground side |
| `GroundMOProxy` | Protocol bridge between ground and space networks |

**App chaining** (earlier "Cascading NMF Apps"): an App consumes the services of another App, so that the output of one drives the other.
It uses `SpaceMOAdapterImpl.forNMFApp(directoryURI, peerAppName)`; see `docs/source/development-app/app-chaining.rst`.

**NMF Packages** are ZIP files with the extension `.nmfpack`. The Supervisor verifies the SHA-256 of each file when it installs them.
There are six types: `app`, `dependency`, `java`, `mission`, `nmf` and `delta`.
The types `nmf`, `mission` and `java` are baselines: a new version is installed beside the current one, and is not activated by the installation.
A generated filesystem has the factory versions of the types `nmf` and `mission` in `packages/`.

**On board**, the bootloader (`start_supervisor.sh`) selects the software baseline and starts the Supervisor.
`bootloader/config.properties` has its settings, such as `apps-isolation` (`none`, `linux-userspace`, `bubblewrap` or `docker-containers`)
and `access-control` (`enforce`, `audit` or `off`).
Edit the script in `core/nmf-linux-maven-plugin/`, not a generated copy of it.

## Services

```
CCSDS MAL (transport/encoding)
  └─ COM (Archive, ArchiveSync, Directory, Login)
       ├─ MC (Parameter, Action, Aggregation, Alert)
       ├─ Platform (Camera, GPS, AutonomousADCS, SoftwareDefinedRadio,
       │            OpticalDataReceiver, PowerControl,
       │            ArtificialIntelligence, FPGA, SoftwareImages)
       └─ SM (AppsLauncher, PackageManagement, Heartbeat, CommandExecutor)
```

The XML files in `core/mo-services-xml/src/main/resources/xml/` are their specification, and the APIs are generated from them:
`area051-COM.xml`, `area052-Monitor-and-Control.xml`, `area053-Software-Management.xml` and `area054-Platform.xml`.
Do not assume that a service follows the CCSDS standard of the same name: the NMF defines its own COM and M&C services.

- Use the `mo-xml` skill to change them.
- They only change for a major version, and the version of each area is the major version of the NMF: in 6.1 they are frozen.
- `Login` has only a consumer-side implementation today.

## Writing an App or Ground Software

**App**: start from `sdk/examples-apps/blank`.
An App creates a `NanoSatMOConnectorImpl` and initialises it with an MC adapter. Two equivalent APIs are available:

- **Simple (listener) API**: extend `SimpleMonitorAndControlAdapter`; explicit method dispatch, no reflection.
  Example: `sdk/examples-apps/hello-world-simple`.
- **Annotation API**: extend `MonitorAndControlNMFAdapter`, and annotate fields with `@Parameter` and methods with `@Action`.
  Example: `sdk/examples-apps/all-mc-services`.

The `nmf-package-maven-plugin` builds the package of the App, and its configuration lists the services of the Supervisor that the App uses,
for example `<permission>Supervisor.Platform.Camera</permission>`.
Without the permission, calls to the service are refused if the access control is set to `enforce`.

**Ground software**: start from `sdk/examples-ground/simple-ground`, and connect with `GroundMOAdapterImpl`.
Its working directory needs a copy of `sdk/consumer-test-tool/consumer.properties`:
without this file, the connection fails with "Unknown transport factory for protocol: maltcp".

## Running the Playground Environment

The build generates a runnable NMF filesystem under
`sdk/sdk-playground-environment/target/space-filesystem/nanosat-mo-framework/`:

```bash
cd sdk/sdk-playground-environment
./run_Supervisor.sh   # Supervisor with the Orekit simulator; prints the maltcp:// Directory URI
./run_CTT.sh          # GUI, needs a display

# The same without a display. Also -p <provider> if there is more than one, such as the Supervisor and an App
./run_CLI.sh apps-launcher run -r <Directory URI> -p nanosat-mo-supervisor hello-world
./run_CLI.sh parameter list -r <Directory URI> -p hello-world
```

- The Directory URI is also in the file `centralDirectoryService.uri` of the generated filesystem,
  and the logs are in its `logs/` folder: `supervisor/`, `app_<name>/` and `bootloader/`.
- The verbosity is set in `etc/logging.properties` (`java.util.logging`).
- The data of each provider, such as its Archive, is in `~/.nmf-apps/<name>/` and survives a new build.
  After a change of a stored data type, delete the Archive (`nmf-internal/comArchive_v6.db`).
- A test that must not change this data can run with another folder in its place:
  `unshare --map-current-user --keep-caps -m sh -c 'mount --bind <folder> ~/.nmf-apps && ./run_Supervisor.sh'`

## Conventions

- **Code**: log only with `java.util.logging`; no other logging library.
  New code has one `catch` block for each exception type, and no multi-catch.
  Public classes and methods have complete Javadoc.
  New files have the licence header of the other files, with the current year.
- **Tests**: a fix comes with a test that fails without it.
  Slow tests go into a testbed, not into the root build.
  If a test or a CI job fails, find and fix the cause; do not raise its limit or weaken the check.
- **CTT**: do not edit the code between `//GEN-BEGIN` and `//GEN-END` by hand; NetBeans generates it from the `.form` files.
- **Text** (documentation, comments, logs, commit messages): plain technical English, and "App" instead of "application".
  Markdown and reStructuredText have one sentence per line.
- **Documentation**: a change of the behaviour includes its page in `docs/source/`.
  Build the pages only from inside `docs/`: `conf.py` runs shell commands in the current folder.
- **Release notes**: add one line to the version in development in `RELEASE_NOTES.md`, and do not reword those of released versions.
  The steps of a release are in `RELEASING.md`.
- **Security**: a vulnerability gets an advisory in `security-toolkit/SECURITY_ADVISORIES.md` and a test in the toolkit.
  Normal bugs, and weaknesses that only allow Denial of Service, get a line in the release notes instead.
- **This file**: if a change makes a statement here wrong, correct it in the same commit.
