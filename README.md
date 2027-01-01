<p align="left">
  <a href="https://nanosat-mo-framework.github.io/">
    <img src="https://nanosat-mo-framework.github.io/img/NMF_logo_1124_63.png" alt="NanoSat MO Framework" title="NanoSat MO Framework" width="600"/>
  </a>
</p>

# NanoSat MO Framework

[![Maven Central](https://img.shields.io/maven-central/v/int.esa.nmf/nanosat-mo-framework)](https://central.sonatype.com/artifact/int.esa.nmf/nanosat-mo-framework)
[![Build Status](https://github.com/esa/nanosat-mo-framework/actions/workflows/testbeds.yml/badge.svg)](https://github.com/esa/nanosat-mo-framework/actions/workflows/testbeds.yml)
[![Security Tests](https://github.com/esa/nanosat-mo-framework/actions/workflows/security.yml/badge.svg)](https://github.com/esa/nanosat-mo-framework/actions/workflows/security.yml)

The **NanoSat MO Framework (NMF)** is an open-source software framework
developed by the European Space Agency (ESA) for building and operating **software-defined satellites**.

**NMF pioneered the concept of Apps in space**,
bringing the flexibility of smartphone applications to satellite software.
Just like on a smartphone, Apps can be installed, started, stopped and updated at any time,
including after the satellite has been launched.

Apps interact with spacecraft payloads and subsystems through the NMF services,
allowing developers to focus on application functionality rather than the underlying hardware.
This approach enables modular, reusable software and allows the same App to run across different satellite platforms.

NMF has demonstrated its capabilities in orbit on two ESA missions:
**OPS-SAT (2019–2024)** and **ɸ-Sat-2 (since 2024)**.

<p align="center">
  <img src="docs/source/images/cubesat-iberia.png" alt="The simulated CubeSat over the Atlantic, near the Iberian Peninsula, rendered in Celestia" width="840"/>
  <br/>
  <em>Simulated spacecraft flying over the Atlantic, near the Iberian Peninsula, visualised in <a href="celestia">Celestia</a>.</em>
</p>

## Key Capabilities

NMF provides the software infrastructure and development ecosystem
needed to build flexible, secure and intelligent satellite systems.

### Software-Defined Satellites

- Deploy new functionality in orbit through independently managed Apps,
  without modifying the underlying spacecraft software.
- Install, start, stop and update Apps remotely.
- Chain Apps together, allowing one App to process or build upon the results of another.
- Apply delta updates (beta), transferring only the differences between software versions.
  For example, the [delta package](core/nmf-package-delta) between NMF 5.1 and 6.0 is approximately 0.4 MB,
  compared to 16 MB for the complete package.
- Update not only Apps, but also the NanoSat MO Framework, mission software and Java runtime.
  If a new NMF version fails to start, the bootloader can revert to the last working version.

### Cybersecurity

- Isolate Apps from one another and from the underlying system through sandboxing or containerisation.
- Control access to spacecraft functionality through explicitly declared services and ground-approved permissions.
- Enforce package integrity through SHA-256 checksums and signed ground commands.
  By default, the Supervisor rejects unsigned commands and packages without an approved checksum.
  The development environment described in [Getting Started](#getting-started) accepts both, to simplify testing.
- Continuously validate security through automated [security tests](security-toolkit),
  executed as part of the development workflow.

### On-Board Intelligence and AI

- Run AI models on board, processing data locally and transmitting only relevant results to ground.
- Support intelligent data-processing chains.
  On ESA's ɸ-Sat-2 mission, for example, one App classified image tiles
  while another processed only those identified as cloud-free.
- Integrate ground-based AI assistants with spacecraft functionality
  through the [MCP adapter](sdk/mcp-adapter) (prototype),
  enabling assistants to inspect parameters, execute actions, install packages and access camera imagery.

### Distributed and Swarm Operations

- Enable Apps to interact with services provided by Apps on other satellites through inter-satellite links (ISL).
- Support distributed satellite applications and multi-spacecraft operations.
- Simulate complete satellite constellations on a single computer
  using the [Constellation Management Tool](nmf-mission-swarms),
  including the deployment and execution of Apps across simulated spacecraft.

### Open Standards and Interoperability

- Build on the CCSDS Mission Operations (MO) standards,
  providing standardised interfaces for satellite applications and ground systems.
- Allow ground software and on-board Apps to interact through the same service interfaces.
- Decouple application functionality from the underlying transport protocol, supporting flexible system integration.

### Software Development Ecosystem

- Develop and test Apps on a standard computer before deploying them to a spacecraft.
- Provide a spacecraft simulator, example Apps and ground software tools as part of the SDK.
- Support mission integration through reusable components and a common software architecture.

## Architecture Overview

NMF is built around three fundamental elements: the Supervisor, Apps and the NMF Services.

```mermaid
flowchart LR
    ground[Ground software,<br/>ground tools,<br/>AI assistants]

    subgraph satellite [Satellite]
        supervisor[Supervisor]
        app1[App]
        app2[App]
        hardware[Camera, GPS, ADCS,<br/>radio, AI processor, ...]
    end

    subgraph other [Another satellite]
        app3[App]
    end

    ground <--> app1
    ground <--> supervisor
    supervisor <--> app1
    supervisor <--> app2
    supervisor <--> hardware
    app2 <--> app3
```

**Supervisor**

The Supervisor is the central on-board component responsible for managing the lifecycle of Apps.
It installs, starts and stops Apps and provides controlled access to spacecraft payloads and subsystems.

**Apps**

Apps are independent software processes that implement mission-specific functionality.
They expose parameters, actions and alerts that can be accessed by ground systems and other Apps.

**NMF Services**

The framework provides services based on CCSDS Mission Operations standards.
These services define how Apps and ground systems interact with the spacecraft,
abstracting the underlying hardware and communication infrastructure.

### On-Board Requirements

The concept of NMF is not bound to a programming language: it can also be implemented in others, such as C.
This repository contains the Java implementation, which needs the following on board:

- Linux (x86-64 or ARM).
- Java 21 or later.
- 128 MB of free RAM for the Supervisor and one small App.
  Each further App needs 50 MB or more.
- 15 MB of disk space, without the Java runtime.

The only external library, SQLite, is included.

## Getting Started

The following steps will build NMF, launch the spacecraft simulator and start the Consumer Test Tool (CTT),
providing an initial environment to explore the framework.

### Prerequisites

- Java Development Kit (JDK) 21 or later.
- Apache Maven.
- Linux environment (x86-64 or ARM).

On Debian/Ubuntu, the prerequisites can be installed using:

```bash
sudo apt-get install openjdk-21-jdk maven
```

### Build the Framework

Clone the repository and build the project:

```bash
git clone https://github.com/esa/nanosat-mo-framework.git
cd nanosat-mo-framework
mvn clean install
```

### Run the Development Environment

Start the Supervisor and spacecraft simulator:

```bash
sdk/sdk-playground-environment/run_Supervisor.sh
```

In a separate terminal, start the Consumer Test Tool:

```bash
sdk/sdk-playground-environment/run_CTT.sh
```

The [Quick Start Guide](https://nanosat-mo-framework.github.io/sphinx-docs/index.html#quickstart/index) explains how to connect the Consumer Test Tool
to the Supervisor and start your first example App.

## Documentation and Resources

The [NMF documentation](https://nanosat-mo-framework.github.io/sphinx-docs/index.html) provides guidance for users, developers and mission integrators.

| Documentation                                                                                                         | Description                                                                 |
| --------------------------------------------------------------------------------------------------------------------- | --------------------------------------------------------------------------- |
| [Quick Start](https://nanosat-mo-framework.github.io/sphinx-docs/index.html#quickstart/index)                         | Build and run NMF and deploy your first App                                 |
| [Concepts](https://nanosat-mo-framework.github.io/sphinx-docs/index.html#concepts/index)                              | Core concepts, including the Supervisor, Apps, NMF Packages and MO Services |
| [App Development](https://nanosat-mo-framework.github.io/sphinx-docs/index.html#development-app/index)                | Develop and test satellite Apps                                             |
| [Ground Software Development](https://nanosat-mo-framework.github.io/sphinx-docs/index.html#development-ground/index) | Develop software that interacts with NMF                                    |
| [Mission Development](https://nanosat-mo-framework.github.io/sphinx-docs/index.html#development-mission/index)        | Integrate NMF into a new satellite mission                                  |
| [Tools](https://nanosat-mo-framework.github.io/sphinx-docs/index.html#tooling/index)                                  | Simulator, Consumer Test Tool, command-line tools and Celestia              |
| [MO Service Definitions](core/mo-services-xml)                                                                        | Definition of the framework's Mission Operations services                   |
| [Release Notes](RELEASE_NOTES.md)                                                                                     | Changes and improvements across releases                                    |

Additional resources:

- [Official NMF Website](https://nanosat-mo-framework.github.io/)
- [GitHub Releases](https://github.com/esa/nanosat-mo-framework/releases)
- [Maven Central](https://central.sonatype.com/artifact/int.esa.nmf/nanosat-mo-framework)
- [Wikipedia](https://en.wikipedia.org/wiki/NanoSat_MO_Framework)
- [Research Dissertation](https://www.researchgate.net/publication/321825076) underlying the research project
  initiated at Graz University of Technology in partnership with ESA.

## Repository Structure

The repository is organised into the following main components:

| Directory                                                    | Description                                                                                          |
| ------------------------------------------------------------ | ---------------------------------------------------------------------------------------------------- |
| [core](core)                                                 | Framework implementation, including services, Supervisor, App interfaces, packages and Maven plugins |
| [sdk](sdk)                                                   | Ground tools, example Apps, ground software examples and development environment                     |
| [nmf-mission-simulator-orekit](nmf-mission-simulator-orekit) | Spacecraft simulator with orbit, attitude and payload models, based on Orekit                        |
| [nmf-mission-simulator-lite](nmf-mission-simulator-lite)     | Spacecraft simulator with a simplified orbit model                                                   |
| [nmf-mission-raspberry-pi](nmf-mission-raspberry-pi)         | NMF implementation for Raspberry Pi                                                                  |
| [nmf-mission-swarms](nmf-mission-swarms)                     | Satellite constellation and swarm functionality                                                      |
| [nmf-mission-barebone](nmf-mission-barebone)                 | Minimal mission implementation and starting point for new missions                                   |
| [celestia](celestia)                                         | 3D visualisation of simulated spacecraft                                                             |
| [security-toolkit](security-toolkit)                         | Security tests and advisories                                                                        |
| [testbeds](testbeds)                                         | Integration and system-level tests                                                                   |
| [docs](docs)                                                 | Project documentation                                                                                |

## Releases and Support

Official releases are published on [GitHub Releases](https://github.com/esa/nanosat-mo-framework/releases)
and [Maven Central](https://central.sonatype.com/artifact/int.esa.nmf/nanosat-mo-framework).

### Bug Reporting

Bug reports and feature requests can be submitted through [GitHub Issues](https://github.com/esa/nanosat-mo-framework/issues).

Please do not report security vulnerabilities through GitHub Issues.
Refer to the [Security Policy](SECURITY.md) for the appropriate reporting procedure.

### Licence

The NanoSat MO Framework is licensed under the
**European Space Agency Public License (ESA-PL), Weak Copyleft, Version 2.4**.

See the [full licence text](LICENCE.md) for details.

