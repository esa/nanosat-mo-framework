=========
Packaging
=========

.. contents:: Table of contents
   :local:

NMF Apps are distributed as **NMF Packages** — ``.nmfpack`` ZIP archives produced by the
``nmf-package-maven-plugin``. For the package format and lifecycle, see :doc:`../concepts/packages`. This page
covers the build-side configuration.

Adding the plugin to your app
-----------------------------

Add the following to the app's ``pom.xml``:

.. code-block:: xml

   <build>
     <plugins>
       <plugin>
         <groupId>int.esa.nmf.core</groupId>
         <artifactId>nmf-package-maven-plugin</artifactId>
         <executions>
           <execution>
             <phase>package</phase>
             <goals>
               <goal>generate-nmf-package</goal>
             </goals>
             <configuration>
               <mainClass>esa.mo.nmf.apps.MyApp</mainClass>
               <libs>
                 <!-- Additional files or folders to bundle. -->
                 <!-- <lib>${basedir}/calibration-data</lib> -->
               </libs>
             </configuration>
           </execution>
         </executions>
       </plugin>
     </plugins>
   </build>

Configuration
-------------

- ``<mainClass>`` — the fully qualified name of the app's entry point (the class containing
  ``main(String[])``).
- ``<libs>`` — paths to additional files or directories to bundle with the JAR. Use this for models, lookup
  tables, calibration data, or any resource the app needs at runtime that is not on the classpath.
- ``<maxHeap>`` — the app's maximum heap size, ``128m`` by default.
  Set it if the app needs more memory, for example to process images; otherwise the app fails with an
  ``OutOfMemoryError``.
- ``<minHeap>`` — the app's initial heap size, ``16m`` by default.

The generated start script applies both limits, whether the Supervisor starts the app or the script is run directly.
To try another limit without rebuilding the package, run the script with ``JAVA_OPTS="-Xmx256m"``.

Building a package
------------------

The package is built as part of the normal build:

.. code-block:: bash

   mvn clean install

The resulting ``<app-name>-<version>.nmfpack`` is produced in the project's ``target/`` directory. Inspect
it with any ZIP utility.

The metadata file
-----------------

Every package contains ``package-metadata.properties`` at its root with package name, version, type, creation
timestamp, and one entry per bundled file with its installed path and SHA-256 checksum.
The Supervisor's ``PackageManagement`` service verifies these checksums before installing.

See :doc:`../concepts/packages` for the metadata schema and the in-archive directory layout.

Distribution
------------

The ``.nmfpack`` file is the deliverable; how it reaches the spacecraft is mission-specific. See
:doc:`../specific-missions/index` for mission-specific guidance.

Linux deployment artefacts
--------------------------

For initial hardware deployment, the ``nmf-linux-maven-plugin`` generates a Linux filesystem layout and a
``setup_linux_userspace.sh`` script. This is used to seed a new spacecraft host with an NMF installation before any
apps are installed via ``PackageManagement``. The plugin is configured similarly to the package plugin; see
the mission-specific deployment pages for examples.
