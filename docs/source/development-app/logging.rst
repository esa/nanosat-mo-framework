=======
Logging
=======

.. contents:: Table of contents
   :local:

NMF Apps use ``java.util.logging`` (``JUL``) for log output. The framework does not impose a logging facade;
an app may log directly via ``Logger.getLogger(...)``.

Log destinations
----------------

By default, log output is written to:

- **Console** — the standard output of the JVM process. The Supervisor captures this stream and republishes it
  via the ``AppsLauncher.monitorExecution`` PubSub operation, so connected consumers (such as the CTT) see it
  in real time.
- **File** — the start script of an installed app also writes its output to a daily file in
  ``logs/app_<app-name>/`` in the NMF directory.

Configuration
-------------

The Supervisor reads its logging configuration from ``etc/logging.properties`` in the NMF directory.
An app uses the default configuration of the JVM, which logs ``INFO`` and above to the console,
unless it is launched with the ``-Djava.util.logging.config.file=...`` system property.

A typical configuration sets the global level and overrides specific package levels:

.. code-block:: properties

   handlers=java.util.logging.ConsoleHandler
   .level=INFO
   java.util.logging.ConsoleHandler.level=ALL
   java.util.logging.ConsoleHandler.formatter=java.util.logging.SimpleFormatter
   esa.mo.level=FINE

The log of the Supervisor has a maximum size of 50 MB per day, so that log messages cannot fill the storage.
When it is reached, the Supervisor logs that, and nothing more until the next day or its next start.
The property ``esa.mo.nmf.supervisor.maxLogSizePerDayKb`` in ``etc/logging.properties`` sets another maximum, in KB.

The log of each app has a maximum size too, which is also 50 MB per day.
The property ``esa.mo.nmf.apps.maxLogSizePerDayKb`` in the same file sets another maximum for all the apps.
An app that reaches it continues to run, but what it prints goes neither to its log nor to
``AppsLauncher.monitorExecution`` until the next day or its next start.
An app that is started without the Supervisor has the default maximum, unless it is launched with that property as a
system property.

Logging from app code
---------------------

.. code-block:: java

   private static final Logger LOGGER = Logger.getLogger(MyApp.class.getName());

   LOGGER.log(Level.INFO, "Processing image {0}", filename);
   LOGGER.log(Level.SEVERE, "Capture failed", ex);

Use parameterised messages (``{0}``, ``{1}``, …) rather than string concatenation so that argument formatting
is deferred until the message is actually written.

Observing logs from the ground
------------------------------

A ground consumer can subscribe to an app's log output by invoking ``AppsLauncher.monitorExecution`` on the
Supervisor with the target app's identifier. The CTT exposes this through the Apps Launcher Service tab.

The Supervisor publishes the output of an app once per second, and at most 1 MB of it each time.
An app that prints more than that has to wait until the Supervisor has published it.
