/* ----------------------------------------------------------------------------
 * Copyright (C) 2022      European Space Agency
 *                         European Space Operations Centre
 *                         Darmstadt
 *                         Germany
 * ----------------------------------------------------------------------------
 * System                : ESA NanoSat MO Framework
 * ----------------------------------------------------------------------------
 * Licensed under European Space Agency Public License (ESA-PL) Weak Copyleft – v2.4
 * You may not use this file except in compliance with the License.
 *
 * Except as expressly set forth in this License, the Software is provided to
 * You on an "as is" basis and without warranties of any kind, including without
 * limitation merchantability, fitness for a particular purpose, absence of
 * defects or errors, accuracy or non-infringement of intellectual property rights.
 * 
 * See the License for the specific language governing permissions and
 * limitations under the License. 
 * ----------------------------------------------------------------------------
 */
package esa.mo.com.impl.archive.db;

import java.io.File;
import java.io.IOException;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * The class that bridges the COM Archive logic to the actual database backend.
 *
 * @author Cesar Coelho
 */
public class DatabaseBackend {

    /** The logger. */
    public static final Logger LOGGER = Logger.getLogger(DatabaseBackend.class.getName());

    private static final String DRIVER_CLASS_NAME = "org.sqlite.JDBC"; // SQLite JDBC Driver

    private static final String DATABASE_NAME = "sqlite"; // SQLite

    // This version is not necessarily following the version of the POM file
    // The reason is that the MO APIs may remain the same between different versions
    // When there are changes in any of the MO APIs, the version on this filename needs to be incremented!
    private static final String DATABASE_LOCATION_NAME = "comArchive_v001.db";

    private static final String MEMORY_DB_OPTION = ":memory:";

    private static final int SQLITE_BUSY = 5; // The error code of SQLite

    private final String jdbcDriver;
    private final String url;
    private final String user;
    private final String password;
    private Connection serverConnection;
    private boolean indexCreated = false;
    /** The is postgres. */
    public boolean isPostgres = false;

    // Prepared statements storage for currently active connection
    private PreparedStatements preparedStatements;

    /**
     * Creates a new {@code DatabaseBackend}.
     */
    public DatabaseBackend() {
        String urlP = System.getProperty("esa.nmf.archive.persistence.jdbc.url");

        if (null != urlP && !urlP.isEmpty()) {
            this.url = urlP;
        } else {
            File dbFile = getDatabaseFile();
            boolean writableFs = true;
            // Check if we are operating on Read-Only FS
            if (dbFile.exists()) {
                if (!dbFile.canWrite()) {
                    writableFs = false;
                }
            } else {
                try {
                    // False when it was created in the meantime: then it must be writable
                    if (!dbFile.createNewFile() && !dbFile.canWrite()) {
                        writableFs = false;
                    }
                } catch (IOException e) {
                    writableFs = false;
                }
            }
            if (writableFs) {
                LOGGER.info("DB file writable - defaulting to non-volatile COM Archive");
                this.url = "jdbc:" + DATABASE_NAME + ":" + dbFile.getAbsolutePath();
            } else {
                LOGGER.info("DB file not writable - defaulting to in-memory COM Archive");
                this.url = "jdbc:" + DATABASE_NAME + ":" + MEMORY_DB_OPTION;
            }
        }

        String driver = System.getProperty("esa.nmf.archive.persistence.jdbc.driver");
        this.jdbcDriver = (null != driver && !driver.isEmpty()) ? driver : DRIVER_CLASS_NAME;
        String userP = System.getProperty("esa.nmf.archive.persistence.jdbc.user");
        this.user = (null != userP && !userP.isEmpty()) ? userP : null;
        String pass = System.getProperty("esa.nmf.archive.persistence.jdbc.password");
        this.password = (null != pass && !pass.isEmpty()) ? pass : null;
    }

    private File getDatabaseFile() {
        return new File(DATABASE_LOCATION_NAME);
    }

    /**
     * Returns the connection. Only the thread that executes the transactions
     * may use it.
     *
     * @return the connection
     */
    public Connection getConnection() {
        return serverConnection;
    }

    /**
     * Returns the prepared statements.
     *
     * @return the prepared statements
     */
    public PreparedStatements getPreparedStatements() {
        return preparedStatements;
    }

    /**
     * Starts the database backend by starting the Database Driver, check if a
     * migration to the new tables is needed, and creates the main COM Objects
     * table if it does not exist.
     *
     * @param dbProcessor The transactions processor.
     */
    public void startBackendDatabase(final TransactionsProcessor dbProcessor) {
        startDatabaseDriver(this.url, this.user, this.password);

        try {
            String blobType = "BLOB";
            if (this.url.contains("postgresql")) {
                blobType = "bytea";
                isPostgres = true;
            }
            Statement query = serverConnection.createStatement();
            query.execute("CREATE TABLE IF NOT EXISTS COMObjectEntity (objectTypeId INTEGER NOT NULL, objId BIGINT NOT NULL, domainId INTEGER NOT NULL, objBody " + blobType + ", providerURI INTEGER, relatedLink BIGINT, timestampArchiveDetails BIGINT, PRIMARY KEY (objectTypeId, objId, domainId))");
        } catch (SQLException ex) {
            Logger.getLogger(DatabaseBackend.class.getName()).log(Level.SEVERE, null, ex);
        }

        preparedStatements = new PreparedStatements(serverConnection);
        try {
            preparedStatements.init(isPostgres);
        } catch (SQLException ex) {
            LOGGER.log(Level.SEVERE, "Could not prepare the SQL statements. Application will exit!", ex);
            System.exit(0);
        }

    }

    /**
     * Returns whether a transaction failed because another process uses the
     * database, so that it can be tried again.
     *
     * @param ex the exception of the transaction
     * @return true if another process has locked the database
     */
    boolean isLocked(final SQLException ex) {
        return !isPostgres && (ex.getErrorCode() & 0xFF) == SQLITE_BUSY;
    }

    /**
     * Creates the database indexes if they do not already exist.
     */
    public void createIndexesIfFirstTime() {
        if (indexCreated) {
            return;
        }
        try {
            Statement statement = serverConnection.createStatement();
            statement.execute("CREATE INDEX IF NOT EXISTS index_related2 ON COMObjectEntity (relatedLink)");
            statement.execute(
                    "CREATE INDEX IF NOT EXISTS index_timestampArchiveDetails2 ON COMObjectEntity (timestampArchiveDetails)");
            indexCreated = true;
        } catch (SQLException ex) {
            Logger.getLogger(DatabaseBackend.class.getName()).log(Level.SEVERE, null, ex);
        }
    }

    private void startDatabaseDriver(String url2, String user, String password) {
        try {
            // Connect to the database
            LOGGER.log(Level.INFO, "Attempting to establish a connection to the database:\n >> " + url2);

            if (jdbcDriver.equals(DRIVER_CLASS_NAME)) {
                serverConnection = DriverManager.getConnection(url2);
            } else {
                serverConnection = DriverManager.getConnection(url2, user, password);
            }
        } catch (SQLException ex) {
            if (jdbcDriver.equals(DRIVER_CLASS_NAME)) {
                LOGGER.log(Level.WARNING, "Unexpected exception ! ", ex);
                String dbName = getDatabaseFile().getName();
                LOGGER.log(Level.INFO, "There was an SQLException, maybe the " + dbName
                        + " folder/file does not exist. Attempting to create it...");
                try {
                    // Connect to the database but also create the database if it does not exist
                    serverConnection = DriverManager.getConnection(url2 + ";create=true");
                    LOGGER.log(Level.INFO, "Successfully created!");
                } catch (SQLException ex2) {
                    LOGGER.log(Level.SEVERE, "Other connection already exists! Error: " + ex2.getMessage(), ex2);
                    LOGGER.log(Level.SEVERE,
                            "Most likely there is another instance of the same application already running. "
                            + "Two instances of the same application are not allowed. The application will exit.");
                    System.exit(0);
                }
            } else {
                LOGGER.log(Level.SEVERE, "Unexpected exception ! " + ex.getMessage(), ex);
                System.exit(0);
            }
        }
    }
}
