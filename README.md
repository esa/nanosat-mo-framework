<p align="left">
  <a href="https://github.com/esa/mo-services-java">
      <img src="https://nanosat-mo-framework.github.io/img/NMF_logo_1124_63.png" alt="esa logo" title="esa" width="600"/>
  </a>
</p>

NanoSat MO Framework
========================

[![Maven Central](https://img.shields.io/maven-central/v/int.esa.nmf/nanosat-mo-framework)](https://central.sonatype.com/artifact/int.esa.nmf/nanosat-mo-framework)
[![Build Status](https://github.com/esa/nanosat-mo-framework/actions/workflows/testbeds.yml/badge.svg)](https://github.com/esa/nanosat-mo-framework/actions/workflows/testbeds.yml)

The [NanoSat MO Framework] is a software framework for small satellites based on CCSDS Mission Operations services.

It introduces the concept of apps in space that can be started and stopped from ground. Apps can retrieve data from the platform through a set of well-defined MO services. Many possibilities for extensions are available due to its modular and flexible design approach which is not limited to the space segment but extends down to ground by providing all the building blocks for a complete and free end-to-end solution.

<p align="center">
  <img src="docs/source/images/cubesat-iberia.png" alt="The simulated CubeSat over the Atlantic, near the Iberian Peninsula, rendered in Celestia" width="840"/>
  <br/>
  <em>The simulated spacecraft flying over the Atlantic, near the Iberian Peninsula, shown in <a href="celestia">Celestia</a>.</em>
</p>

A Software Development Kit (SDK) is available in order to facilitate the development with the [NanoSat MO Framework].

Wikipedia page: https://en.wikipedia.org/wiki/NanoSat_MO_Framework

Documentation: https://nanosat-mo-framework.readthedocs.io/en/latest/

Interfaces of the services: https://dmarszk.github.io/MOWebViewer4NMF/

Research Work Dissertation: https://www.researchgate.net/publication/321825076

[![][ESAImage]][website]

The research was carried by Graz University of Technology in partnership with the European Space Agency.

## Release
The latest NMF SDK release tag can be downloaded in [Releases]. However, the currently recommended distribution channel is directly from Git repository.

## Building Prerequisites

1. Install Java SDK 21 (will work with higher SDKs but 21 is the recommended)
```bash
sudo apt-get install openjdk-21-jdk
```
2. Install Apache Maven
```bash
sudo apt-get install maven
```

## Building Instructions

3. Clone this repository
```bash
git clone https://github.com/esa/nanosat-mo-framework.git
```

4. Build the cloned NanoSat MO Framework project:
```bash
mvn clean install
```

Note that the errors about missing module descriptors during Javadoc generation are to be expected and non-breaking.

In order to produce independently runnable Java executables (JAR artifacts with dependencies - equivalent of statically linked executables), use `mvn install -P assembly-with-dependencies`

## Getting Started

### SDK and examples

More documentation about code examples, SDK packaging and usage is available under [sdk](sdk) directory.

### Logging

This project uses the default Java logger (java.util.Logger) to generate log messages. The verbosity of these log messages can be changed by configuring the ``logging.properties`` file inside the Supervisor's working directory.

## Source Code

The source code of the NanoSat MO Framework can be found on [GitHub].

## Bugs Reporting

Bug Reports can be submitted on: [Issues]

Or directly in the respective source code repository.

## License

The NanoSat MO Framework is **licensed** under:

**[European Space Agency Public License (ESA-PL) Weak Copyleft – v2.4]**.

[![][ESAImage]][website]

[ESAImage]: http://www.esa.int/esalogo/images/logotype/img_colorlogo_darkblue.gif
[European Space Agency Public License (ESA-PL) Weak Copyleft – v2.4]: https://github.com/esa/nanosat-mo-framework/blob/master/LICENCE.md
[GitHub]: https://github.com/esa/nanosat-mo-framework
[Releases]: https://github.com/esa/nanosat-mo-framework/releases
[Issues]: https://github.com/esa/nanosat-mo-framework/issues
[website]: http://www.esa.int/
[NanoSat MO Framework]: https://nanosat-mo-framework.github.io/
