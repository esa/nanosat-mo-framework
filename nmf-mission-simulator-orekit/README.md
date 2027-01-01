## NanoSat MO Framework - Mission - Simulator - Orekit

The simulator contains a set of libraries and tools capable of simulating
most of the spacecraft functionalities available through the NMF.

This project is also an example implementation of mission-specific components of the NMF.

The simulator platform is based on the classic CubeSat missions.

The orbit and the attitude are propagated with Orekit. For a simulator without
that library, which works the orbit out analytically and reports position only,
see `nmf-mission-simulator-lite`.

### Repository content

#### [CubeSat Spacecraft Simulator](cubesat-spacecraft-simulator)

Simulates most of the spacecraft functionalities available through the NMF.

#### [Orekit Resources](orekit-resources)

The Orekit library and the reference data it needs to propagate an orbit.

The data, `orekit-data.zip`, comes from the Orekit data repository, with one change:
its JPL ephemeris is cut to 2015–2050, which takes the zip from 20.7 MB to 9.1 MB.
When the data is updated, cut the new ephemeris again:

```
python3 orekit-resources/cut-jpl-ephemeris.py orekit-resources/src/main/resources/orekit-data.zip 2015 2050
```

`OrekitDataCoverageTest` then checks that the Sun is where the full ephemeris puts it,
that the ephemeris covers the next 10 years,
and that the IGRF magnetic field model covers today.
The simulators cannot start once the data no longer covers the current date.

#### [Platform Services Implementation](platform-services-impl)

Implements NMF Platform Services adapter layer, binding it to the simulator.

#### [Nanosat MO Supervisor](nanosat-mo-supervisor-sim)

Implements Space Applications Supervisor, exposing NMF Platform Services to the space apps.

#### [Nanosat Monolithic](nanosat-monolithic)

Framework for a single, integrated space application, without Supervisor/Apps split.

#### [Celestia](../celestia)

Shows the simulated spacecraft flying, in Celestia, running in a container.

### Building

Invoke `mvn clean install` in the main directory.

### Source Code

The source code of the NanoSat MO Framework can be found on [GitHub].

### Bugs Reporting

Bug Reports can be submitted on: [Issues]


## License

The NanoSat MO Framework is **licensed** under the **[European Space Agency Public License (ESA-PL) Weak Copyleft – v2.4]**.

[![NanoSat MO Framework][NMFImage]][website]

[NMFImage]: https://nanosat-mo-framework.github.io/img/NMF_logo_1124_63.png
[European Space Agency Public License (ESA-PL) Weak Copyleft – v2.4]: https://github.com/esa/nanosat-mo-framework/blob/master/LICENCE.md
[GitHub]: https://github.com/esa
[Issues]: https://github.com/esa/nanosat-mo-framework/issues
[website]: https://nanosat-mo-framework.github.io/
