Releasing
=========

Prerequisites
-------------

1. Get permissions to publish on Maven Central
    * Create a user in the Central Portal [here][portal]
    * Ask for permission to publish in the `int.esa` namespace

2. Make sure you have a GPG client installed and configured. Check [GNUPG][gnupg]
    * Refer to the GPG Guide [here][gnupg_guide] if you need to set up GPG keys for signing
    * Install the GPG client. In Linux:  `sudo apt install gnupg`
    * Generate a Key Pair with:  `gpg --gen-key`
    * Distribute the public Key with: `gpg --keyserver keyserver.ubuntu.com --send-keys XXXXXXXXXXXXXXXXXXXXXXXXXXX`

3. In `~/.m2/settings.xml`, set the following (the username and password are a user token generated in the Central Portal):

```xml
<settings>
  <servers>
    <server>
      <id>ossrh</id>
      <username>your-portal-tokenuser</username>
      <password>your-portal-tokenkey</password>
    </server>
  </servers>
  <profiles>
    <profile>
      <id>ossrh</id>
      <activation>
        <activeByDefault>true</activeByDefault>
      </activation>
      <properties>
        <gpg.keyname>Firstname.Lastname</gpg.keyname>
        <gpg.passphrase>the-passphrase</gpg.passphrase>
      </properties>
    </profile>
  </profiles>
</settings>
```

Release to Maven Central
-------------

1. Do the following tasks sequentially:
    * Make sure that the parent in the root pom.xml is a released version of mo-services-java, not a SNAPSHOT
    * Update the RELEASE_NOTES.md for the impending release
    * Cross-check the documentation in `docs/` against the code, and update what is out of date: the service names and operations, the class names, the file paths, the configuration properties, the version numbers and the code samples
    * Make sure the javadocs generation does not have any errors:  `mvn javadoc:javadoc`
    * Make sure the NMF testbeds are passing
    * Update the versions of ALL the pom files, the `esa.nmf.version` property in the root pom.xml, and the version in CLAUDE.md. Example, from: 6.0-SNAPSHOT to: 6.0
    * Delete the local ~/.m2/repository and make sure that the project can be built from scratch

2. Compile the projects with sources and javadocs (and enter your GPG Passphrase when prompted) and upload them to Maven Central:
```
mvn clean deploy -P release
```
* Note 1: On some Windows machines sometimes the command does not go through. Workaround: Use an Ubuntu VM
* Note 2: The command uploads the release and waits until Maven Central has validated it. It does not publish it, check the next step.

3. Inspect the deployment in the Maven Central Portal [here][oss]
    * Publish it if everything looks alright
    * Or Drop it if there are errors

4. Tag the release (tag name example: release-6.0)
    * Tag: `git tag release-X.Y`
    * Then push it to the repo: `git push origin release-X.Y`

5. Create a Pull Request from the new version branch to master. Please "Squash and Merge" it.

6. Create a GitHub release in: https://github.com/esa/nanosat-mo-framework/releases
    * Attach the NMF Package of the released version (example: nmf-6.0.nmfpack)
    * Take it from `core/nmf-core-package/target/`, as built in step 2, or download it from Maven Central. Do not build it again: the file would not be the same as the published one
    * On Maven Central, the file is named after the Maven module (example: nmf-core-package-6.0.nmfpack). If you take it from there, rename it to nmf-X.Y.nmfpack
    * Attach the generated API documents of the four NMF areas (COM, MC, SM and Platform), with the commands below. They download the files from the run of the workflow "Generate MO API Docs" for the tag, and add them to the release. The run must be finished, and GitHub deletes its files after 90 days
```
gh run download $(gh run list --workflow generate-docs.yml --branch release-X.Y --limit 1 --json databaseId --jq '.[0].databaseId') --dir target/docx
gh release upload release-X.Y target/docx/*/Service_Specification_area05[1-4]-*.docx
```

7. Create a new branch from master:
```
git checkout master
git pull
git checkout -b vA.B
```

8. Bump the versions to the next development version (example, from: 6.0 to: 6.1-SNAPSHOT), in the same places as in step 1, then commit and push. Make sure every pom is updated, including the modules that are detached from the main reactor (`testbeds` and `security-toolkit`), which a single reactor-wide command may miss.

9. Set `nmf.e2e.baseline.version` in `testbeds/testbed-e2e/pom.xml` and in `testbeds/testbed-nmf-packages/pom.xml` to the version that was just released (example: 6.0), once it is available on Maven Central. The first testbed tests the upgrades from that version, and the second one the rollbacks to it. After a major release this is required: the App rollback tests are skipped until it is done.

Extra
-------------
Complete Maven Central publishing guide available [here][sonatype_guide]!

 [portal]: https://central.sonatype.com
 [sonatype_guide]: https://central.sonatype.org/publish/publish-portal-guide/
 [gnupg]: https://www.gnupg.org/
 [gnupg_guide]: https://central.sonatype.org/publish/requirements/gpg/
 [oss]: https://central.sonatype.com/publishing
