# Benchmark Results of the NMF Package Delta

These are the results of 2026-12-30, with the beta of the NMF Package Delta in NMF 6.1-SNAPSHOT.
A Raspberry Pi 3 stands for the computer of a spacecraft.
The last part has all commands that are needed to repeat the benchmark.

## Assessment

For the NMF package, a delta is always worth it.
If `sqlite-jdbc` stays the same, it is 0.4 to 7% of the package, even if several versions of the NMF are skipped.
With a new version of this library, which makes most of the package, it is 6 to 46%.
The Raspberry Pi generates the package from it in 5 to 27 seconds.

For an AI model, it depends on the training.
The delta is 8 to 10% of the package if only the last layers were trained again.
If all layers were trained a little further, it is 52% with int8 weights and 77% with float16 weights.
If the model was trained for another task, the delta is as large as the package, so the package itself can be uploaded.

With the effort `high`, the deltas of the NMF package are 4 to 37% smaller than with `normal`.
On the Raspberry Pi, the package generation then takes 1.2 to 5.1 times longer, 126 seconds at most, and needs 28 MB of heap instead of 8 MB.
As an example, with an uplink of 64 kbit/s, the new package of the case `nmf-sqlite-patch` takes 35 minutes to upload.
Its delta takes 122 seconds with `normal`, and 77 seconds with `high`.
For an AI model with a small change in almost every weight, `high` takes 11 times longer.

### Decisions for NMF 6.1

- The effort `normal` is the default, as it works on small computers too.
  If a computer does not have enough memory for `high`, the action on board fails or takes far too long, and the upload was in vain.
- The effort `high` stays.
  It saves uplink time, which is limited, for time on board, which usually is not.
- The encoding `VCDIFF` is not supported in flight: the goal does not offer it, and the Supervisor refuses a delta that has it.
  Its deltas of the NMF package are 13 to 133% larger than the ones of `NMF`, for about the same time and memory.
  Its code stays, so that the benchmark can still compare the other encodings with it.
- The other options stay during the beta, which is an experimental phase.

### Recommendations for NMF 7.0

| Option | Recommendation | Reason |
|---|---|---|
| `method` | Remove the option, and always use `REBUILD` | Its deltas are up to 2% smaller than the ones of `SMALLEST`, and at most 0.04% larger. It copies the files that cannot be rebuilt, so nothing is lost. The deltas of `COPY` are 2 to 15 times as large. |
| `corrections` | Remove the option, and always use them | Without them, the delta is 5 to 104% larger. |
| `shortestCopy` | Remove the option, and always use 8 | With corrections, 16 and 32 give the same delta, and 4 usually a slightly larger one. |
| `compression` of the Supervisor | Remove the option, and always use `nmf` | `java` saves a third of the time, but fails if the zlib of the Java runtime gives other bytes. |
| `oldContent` of the Supervisor | Remove the option, and always use `file` | The other two are not faster. |
| `oldPackage` of the Supervisor | Remove the option, and always use `auto` | The package and the installed files take about the same time. |

## Cases

Every case is an update of a package from an old to a new version.

The first cases are all updates between the versions 4.0, 5.0, 5.1, 6.0 and 6.1-SNAPSHOT of the NMF.
NMF 5.1 and 6.0 have an official package on Maven Central.
NMF 4.0 and 5.0 have none, so their packages are made from their released JARs.

The next cases are about `sqlite-jdbc`, which makes most of the package.
They have the JARs of NMF 6.0 as the old version, and the ones of NMF 6.1-SNAPSHOT as the new one, with different versions of `sqlite-jdbc`:

| Case | Old version of `sqlite-jdbc` | New version of `sqlite-jdbc` |
|---|---|---|
| `nmf-same-sqlite` | 3.49.1.0 | 3.49.1.0 |
| `nmf-sqlite-patch` | 3.50.1.0 | 3.50.2.0 |
| `nmf-sqlite-minor` | 3.49.1.0 | 3.50.1.0 |
| `nmf-sqlite-large` | 3.49.1.0 | 3.55.0.0 |

The last one is the real change from NMF 6.0 to 6.1.

The packages of the AI models have the weights of published models, as float32, float16 or int8:

| Case | Model | What was trained between the two versions |
|---|---|---|
| `model-last-layers` | SegFormer-b0 | the last layers, which are a tenth of the weights |
| `model-little-further` | Pythia-14M | all layers, for the last 1,000 of 143,000 steps |
| `model-much-further` | Pythia-14M | all layers, for the last 43,000 of 143,000 steps |
| `model-other-task-segformer` | SegFormer-b0 | all layers, for another task |
| `model-other-task-resnet` | ResNet-18 | all layers, for another task |

The new version of `model-last-layers` is made from two published models: it has the last layers of the second one, and all others of the first one.

## Size of the deltas

### Between the versions of the NMF

NMF 4.0, 5.0, 5.1 and 6.0 all have `sqlite-jdbc` 3.49.1.0, and NMF 6.1-SNAPSHOT has 3.55.0.0.
This library is why the deltas to 6.1-SNAPSHOT are so much larger: the last column shows their size if 6.1-SNAPSHOT still had 3.49.1.0.

With the effort `normal`, in bytes and as a share of the new package:

| From / to | 5.0 | 5.1 | 6.0 | 6.1-SNAPSHOT | 6.1-SNAPSHOT with the old `sqlite-jdbc` |
|---|---|---|---|---|---|
| **4.0** | 754,387 (4.6%) | 793,100 (4.9%) | 1,013,728 (6.2%) | 6,718,153 (45.7%) | 1,120,789 (6.7%) |
| **5.0** |  | 70,461 (0.43%) | 460,342 (2.8%) | 6,166,466 (41.9%) | 571,174 (3.4%) |
| **5.1** |  |  | 431,517 (2.7%) | 6,142,765 (41.8%) | 544,953 (3.3%) |
| **6.0** |  |  |  | 5,732,867 (39.0%) | 136,734 (0.82%) |

With the effort `high`:

| From / to | 5.0 | 5.1 | 6.0 | 6.1-SNAPSHOT | 6.1-SNAPSHOT with the old `sqlite-jdbc` |
|---|---|---|---|---|---|
| **4.0** | 712,510 (4.3%) | 746,463 (4.6%) | 969,296 (6.0%) | 6,018,358 (40.9%) | 1,066,018 (6.4%) |
| **5.0** |  | 56,276 (0.35%) | 414,520 (2.5%) | 5,458,669 (37.1%) | 520,288 (3.1%) |
| **5.1** |  |  | 385,337 (2.4%) | 5,430,614 (36.9%) | 493,460 (3.0%) |
| **6.0** |  |  |  | 5,036,849 (34.2%) | 119,876 (0.72%) |

With the encoding `VCDIFF`:

| From / to | 5.0 | 5.1 | 6.0 | 6.1-SNAPSHOT | 6.1-SNAPSHOT with the old `sqlite-jdbc` |
|---|---|---|---|---|---|
| **4.0** | 896,707 (5.4%) | 946,246 (5.8%) | 1,175,543 (7.2%) | 8,405,747 (57.1%) | 1,268,584 (7.6%) |
| **5.0** |  | 162,270 (1.0%) | 669,255 (4.1%) | 7,919,033 (53.8%) | 779,886 (4.7%) |
| **5.1** |  |  | 637,234 (3.9%) | 7,891,508 (53.6%) | 752,419 (4.5%) |
| **6.0** |  |  |  | 7,314,304 (49.7%) | 175,192 (1.1%) |

With `normal` and `high`, a delta that skips versions has about the size of the deltas of its single steps together, or is up to 19% smaller.

From 6.0 to 6.1-SNAPSHOT, the delta has not exactly the size of `nmf-sqlite-large` below, because the snapshot is a later one.

### With different versions of `sqlite-jdbc`

In bytes and as a share of the new package:

| Case | New package | `NMF` (`normal`) | `PREDICTED` (`high`) | `VCDIFF` |
|---|---|---|---|---|
| `nmf-same-sqlite` | 16,632,032 | 128,346 (0.77%) | 112,675 (0.68%) | 163,055 (0.98%) |
| `nmf-sqlite-patch` | 16,660,521 | 977,630 (5.9%) | 613,602 (3.7%) | 2,278,728 (13.7%) |
| `nmf-sqlite-minor` | 16,656,705 | 2,317,430 (13.9%) | 1,868,635 (11.2%) | 3,928,361 (23.6%) |
| `nmf-sqlite-large` | 14,705,885 | 5,725,340 (38.9%) | 5,029,040 (34.2%) | 7,297,980 (49.6%) |

### AI models

As a share of the new package:

| Case | Weights | New package | `NMF` (`normal`) | `PREDICTED` (`high`) | `VCDIFF` |
|---|---|---|---|---|---|
| `model-last-layers` | float32 | 13,801,512 | 9.8% | 9.0% | 10.7% |
| `model-last-layers` | float16 | 6,879,292 | 9.7% | 8.6% | 10.6% |
| `model-last-layers` | int8 | 3,550,578 | 8.2% | 7.2% | 10.7% |
| `model-little-further` | float16 | 26,015,102 | 77.4% | 66.9% | 100.0% |
| `model-little-further` | int8 | 13,351,644 | 52.4% | 43.2% | 99.6% |
| `model-much-further` | float16 | 26,015,102 | 95.9% | 84.4% | 100.0% |
| `model-much-further` | int8 | 13,351,644 | 84.3% | 79.8% | 99.9% |
| `model-other-task-segformer` | float32 | 13,801,130 | 100.0% | 95.5% | 100.0% |
| `model-other-task-segformer` | float16 | 6,877,879 | 100.0% | 94.6% | 99.9% |
| `model-other-task-segformer` | int8 | 3,551,171 | 100.0% | 97.8% | 99.9% |
| `model-other-task-resnet` | float32 | 41,736,223 | 100.0% | 93.2% | 100.0% |
| `model-other-task-resnet` | float16 | 20,768,395 | 100.0% | 93.2% | 100.0% |
| `model-other-task-resnet` | int8 | 9,619,473 | 100.0% | 92.6% | 100.0% |

The delta generation takes up to 100 seconds for a model on the PC below, and up to 13 seconds for the cases of `sqlite-jdbc`.

### Other options

The table shows how they change the size of the `NMF` delta, compared with their defaults (`method=SMALLEST`, `corrections=true`, `shortestCopy=8`):

| Option | `nmf-same-sqlite` | `nmf-sqlite-patch` | `nmf-sqlite-minor` | `nmf-sqlite-large` | Between the versions of the NMF |
|---|---|---|---|---|---|
| `method=COPY` | +143% | +1360% | +522% | +120% | +83% to +867% |
| `method=REBUILD` | -1.9% | -0.2% | -0.1% | -0.1% | -1.7% to 0% |
| `corrections=false` | +19% | +95% | +53% | +25% | +4.9% to +104% |
| `shortestCopy=4` | 0% | 0% | +0.2% | +0.3% | 0% to +0.3% |
| `shortestCopy=16` | 0% | 0% | 0% | 0% | 0% |
| `shortestCopy=32` | 0% | 0% | 0% | 0% | 0% |

## Time and memory on board

This is the time of the package generation on the Raspberry Pi, which includes the verification of the old and of the new package.
Every time is the one of the first generation in a new Java process.
The next ones in the same process are 1 to 4 seconds faster, since Java has then compiled the code.

### Between the versions of the NMF

With the effort `normal`:

| From / to | 5.0 | 5.1 | 6.0 | 6.1-SNAPSHOT | 6.1-SNAPSHOT with the old `sqlite-jdbc` |
|---|---|---|---|---|---|
| **4.0** | 9.9 s | 15 s | 14 s | 24 s | 9.6 s |
| **5.0** |  | 12 s | 14 s | 24 s | 9.4 s |
| **5.1** |  |  | 11 s | 27 s | 12 s |
| **6.0** |  |  |  | 23 s | 6.5 s |

With the effort `high`:

| From / to | 5.0 | 5.1 | 6.0 | 6.1-SNAPSHOT | 6.1-SNAPSHOT with the old `sqlite-jdbc` |
|---|---|---|---|---|---|
| **4.0** | 21 s | 26 s | 32 s | 122 s | 29 s |
| **5.0** |  | 15 s | 24 s | 112 s | 21 s |
| **5.1** |  |  | 21 s | 126 s | 23 s |
| **6.0** |  |  |  | 112 s | 9.6 s |

With the encoding `VCDIFF`:

| From / to | 5.0 | 5.1 | 6.0 | 6.1-SNAPSHOT | 6.1-SNAPSHOT with the old `sqlite-jdbc` |
|---|---|---|---|---|---|
| **4.0** | 8.2 s | 14 s | 14 s | 24 s | 9.1 s |
| **5.0** |  | 12 s | 14 s | 24 s | 9.0 s |
| **5.1** |  |  | 11 s | 27 s | 12 s |
| **6.0** |  |  |  | 21 s | 6.0 s |

The official packages of 5.1 and 6.0 have their JARs compressed a second time, which NMF 6.1 no longer does.
The board has to undo this in the old package, and do it again in the new one, so the updates from and to these two versions take longer.
Without the second compression, the update from 4.0 to 5.1 takes 8.6 seconds instead of 14.8, and the one from 5.0 to 6.0 takes 9.4 seconds instead of 14.4, with `normal`.

Six of these times were measured again, and differ by 5% at most.

### With different versions of `sqlite-jdbc`, and for AI models

| Case | `NMF` (`normal`) | `PREDICTED` (`high`) | `VCDIFF` |
|---|---|---|---|
| `nmf-same-sqlite` | 5.0 s | 8.0 s | 5.1 s |
| `nmf-sqlite-patch` | 23 s | 48 s | 25 s |
| `nmf-sqlite-minor` | 24 s | 67 s | 23 s |
| `nmf-sqlite-large` | 21 s | 107 s | 20 s |
| `model-last-layers-int8` | 4.0 s | 11 s | 4.0 s |
| `model-little-further-int8` | 14 s | 158 s | 12 s |

### Memory

| | `NMF` (`normal`) | `PREDICTED` (`high`) | `VCDIFF` |
|---|---|---|---|
| Smallest heap limit without a loss of speed | 8 MB | 28 MB | 8 MB |
| Memory of the whole Java process | 38 to 51 MB | 49 to 71 MB | 41 to 52 MB |

With less heap, `PREDICTED` gets slower, since Java collects garbage more and more often.
With 23 MB, not even the smallest case was done after 5 minutes.

### Why `PREDICTED` takes longer

It predicts every bit of the delta with tables of 15 MB, which do not fit in the cache of a small processor.
The time depends on how much there is to predict: in the model that was trained a little further, almost every byte has a correction.

In its first version, `PREDICTED` took 122 seconds for `nmf-sqlite-patch` and 220 seconds for `nmf-sqlite-large` on the Raspberry Pi.
It was changed because of this result: the four bits of a half byte are now next to each other in the tables, and the bytes that almost never change have a small table of their own.
Its deltas are about 1% larger since then.

### Comparison with the PC

The cases with different versions of `sqlite-jdbc` and the AI models take this long on the PC:

| Case | `NMF` (`normal`) | `PREDICTED` (`high`) | `VCDIFF` |
|---|---|---|---|
| `nmf-same-sqlite` | 0.2 s | 0.3 s | 0.2 s |
| `nmf-sqlite-patch` | 1.8 s | 2.8 s | 1.8 s |
| `nmf-sqlite-minor` | 1.7 s | 3.6 s | 1.7 s |
| `nmf-sqlite-large` | 1.5 s | 5.1 s | 1.5 s |
| `model-last-layers-int8` | 0.2 s | 0.5 s | 0.2 s |
| `model-little-further-int8` | 0.8 s | 4.9 s | 0.7 s |

### Options of the Supervisor

They were compared on the Raspberry Pi, for the `NMF` delta of `nmf-sqlite-patch`.
These times are not the ones of the first generation, but the median of the next ones:

| `compression` | `oldContent` | `oldPackage=package` | `oldPackage=installed-files` |
|---|---|---|---|
| `nmf` | `file` | 19.9 s | 19.1 s |
| `nmf` | `mapped-file` | 19.9 s | 19.0 s |
| `nmf` | `memory` | 20.3 s | 19.4 s |
| `java` | `file` | 13.4 s | 12.7 s |
| `java` | `mapped-file` | 13.4 s | 12.6 s |
| `java` | `memory` | 13.9 s | 13.1 s |

## Computers

| | Raspberry Pi | PC |
|---|---|---|
| Model | Raspberry Pi 3 Model B Rev 1.2, 1 GB of memory | Laptop |
| Processor | 4 Cortex-A53 cores at 1.2 GHz, 512 KB of cache | AMD Ryzen 7 7840U |
| System | Raspbian 10, 32-bit | Linux, 64-bit |
| Java | BellSoft Liberica JRE 21.0.13.1 | OpenJDK 21.0.9 |

The package generation uses one core.
On the Raspberry Pi, it ran with the lowest priority, next to other software that was already running there.

## Limits of the results

- Only one small computer was measured. A slower one takes longer, and `PREDICTED` also depends on the cache and the speed of the memory.
- The new version of the NMF is a snapshot, so the sizes are a little different when the benchmark is repeated with a later one.
- The deltas between the versions of the NMF show what to expect, but none of them can be used in flight: the action that generates a package from a delta comes with NMF 6.1. The first one that can be used is from 6.1 to the next version.
- The AI models are published ones, and not the ones of a mission.

## Process

The benchmark has two classes in `testbeds/testbed-performance`:

- `PackageDeltaBenchmark` creates the packages, generates the deltas (`ground`), and generates the packages from the deltas (`board`).
- `ModelConverter` converts a published AI model to float32, float16 or int8.

The commands below are for `bash` on Linux, and need Maven, Java 21, `curl` and `unzip`.

### 1. Tools

In the root of the repository, with `WORK` set to an empty folder that has about 5 GB of space:

```bash
NEW=$PWD/core/nmf-core-package/target/nmf-6.1-SNAPSHOT.nmfpack
mvn install -DskipTests
mvn package -DskipTests -f testbeds/testbed-performance/pom.xml
mkdir -p $WORK/tools $WORK/downloads
unzip -qj $NEW 'jars-nmf/*.jar' -d $WORK/tools
cp testbeds/testbed-performance/target/testbed-performance-6.1-SNAPSHOT.jar $WORK/tools
benchmark() { java -cp "$WORK/tools/*" esa.mo.nmf.testbed.performance.delta.PackageDeltaBenchmark "$@"; }
convert() { java -cp "$WORK/tools/*" esa.mo.nmf.testbed.performance.delta.ModelConverter "$@"; }
```

### 2. Deltas of the NMF package with different versions of `sqlite-jdbc`

The old package has the JARs of NMF 6.0, and the new package has the ones of this version of the NMF.
The version of `sqlite-jdbc` is exchanged in both, since this library makes most of the package.

```bash
CENTRAL=https://repo1.maven.org/maven2
curl -fsSL -o $WORK/downloads/nmf-6.0.nmfpack $CENTRAL/int/esa/nmf/core/nmf-core-package/6.0/nmf-core-package-6.0.nmfpack
for version in 3.49.1.0 3.50.1.0 3.50.2.0 3.55.0.0; do
    curl -fsSL -o $WORK/downloads/sqlite-jdbc-$version.jar $CENTRAL/org/xerial/sqlite-jdbc/$version/sqlite-jdbc-$version.jar
done

# Arguments: name of the case, sqlite-jdbc of the old package, sqlite-jdbc of the new package
nmf_case() {
    local case=$WORK/cases/$1
    mkdir -p $case/old $case/new
    unzip -qj $WORK/downloads/nmf-6.0.nmfpack 'jars-nmf/*.jar' -x '*/sqlite-jdbc-*' -d $case/old
    unzip -qj $NEW 'jars-nmf/*.jar' -x '*/sqlite-jdbc-*' -d $case/new
    cp $WORK/downloads/sqlite-jdbc-$2.jar $case/old
    cp $WORK/downloads/sqlite-jdbc-$3.jar $case/new
    benchmark package nmf 1.0 $case/old $case
    benchmark package nmf 2.0 $case/new $case
    benchmark ground $case/nmf-1.0.nmfpack $case/nmf-2.0.nmfpack $case/deltas
}

nmf_case nmf-same-sqlite 3.49.1.0 3.49.1.0
nmf_case nmf-sqlite-patch 3.50.1.0 3.50.2.0
nmf_case nmf-sqlite-minor 3.49.1.0 3.50.1.0
nmf_case nmf-sqlite-large 3.49.1.0 3.55.0.0
```

### 3. Deltas between the versions of the NMF

NMF 5.1 and 6.0 have an official package on Maven Central.
The packages of 4.0 and 5.0 are made from the JARs that these versions have in `jars-nmf`.
In 4.0, these are `nanosat-mo-supervisor`, `nanosat-mo-connector` and what they depend on, and in 5.0, `nmf-composites` and what it depends on.

```bash
RELEASES=$WORK/releases
mkdir -p $RELEASES
curl -fsSL -o $RELEASES/nmf-5.1.nmfpack $CENTRAL/int/esa/nmf/core/nmf-core-package/5.1/nmf-core-package-5.1.nmfpack
cp $WORK/downloads/nmf-6.0.nmfpack $NEW $RELEASES

# Arguments: version, and the artifacts that are packaged with what they depend on
package_of_version() {
    local folder=$RELEASES/$1 artifact
    for artifact in "${@:2}"; do
        curl -fsSL --create-dirs -o $folder/$artifact/pom.xml $CENTRAL/int/esa/nmf/core/$artifact/$1/$artifact-$1.pom
        mvn dependency:copy-dependencies dependency:copy -f $folder/$artifact/pom.xml -DincludeScope=runtime \
            -Dartifact=int.esa.nmf.core:$artifact:$1 -DoutputDirectory=$folder/files/jars-nmf/$1
    done
    benchmark package nmf $1 $folder/files $RELEASES
}
package_of_version 4.0 nanosat-mo-supervisor nanosat-mo-connector
package_of_version 5.0 nmf-composites

# NMF 6.1-SNAPSHOT with the sqlite-jdbc of the other versions
unzip -q $NEW 'jars-nmf/*' -x '*/sqlite-jdbc-*' -d $RELEASES/old-sqlite
cp $WORK/downloads/sqlite-jdbc-3.49.1.0.jar $RELEASES/old-sqlite/jars-nmf/6.1-SNAPSHOT
benchmark package nmf 6.1-SNAPSHOT-old-sqlite $RELEASES/old-sqlite $RELEASES

for update in 4.0:5.0 {4.0,5.0}:5.1 {4.0,5.0,5.1}:6.0 {4.0,5.0,5.1,6.0}:6.1-SNAPSHOT{,-old-sqlite}; do
    benchmark ground $RELEASES/nmf-${update%:*}.nmfpack $RELEASES/nmf-${update#*:}.nmfpack $RELEASES/${update/:/-to-}
done

# 5.1 and 6.0 as NMF 6.1 packages them, where the JARs are not compressed a second time
for update in 4.0:5.1 5.0:6.0; do
    old=${update%:*} new=${update#*:}
    unzip -q $RELEASES/nmf-$new.nmfpack 'jars-nmf/*' -d $RELEASES/$new
    benchmark package nmf $new $RELEASES/$new $RELEASES/stored
    benchmark ground $RELEASES/nmf-$old.nmfpack $RELEASES/stored/nmf-$new.nmfpack $RELEASES/stored/$old-to-$new
done
```

### 4. Deltas of AI models

The models are downloaded in fixed revisions.
They have their own licences, and are only used for the measurement.

```bash
# Arguments: name of the file, repository, revision
model() { curl -fsSL -o $WORK/downloads/$1.safetensors https://huggingface.co/$2/resolve/$3/model.safetensors; }
model segformer-base nvidia/segformer-b0-finetuned-ade-512-512 489d5cd81a0b59fab9b7ea758d3548ebe99677da
model segformer-satellite sawthiha/segformer-b0-finetuned-deprem-satellite 9d43e4753f74dd8dec9483b68521ff7726438322
model resnet-base microsoft/resnet-18 65a5785d9156231087c481e0c7dd33a5ff6f7e3e
model resnet-flowers suato/resnet18-oxford-flowers dbf2537f76384fe3d08f70c1008fd55826670ae5
model pythia-100000 EleutherAI/pythia-14m d8ef477bd905f3cceeb9327b0cefba4f6f9895ac
model pythia-142000 EleutherAI/pythia-14m cca39af689139d049aedf10206e932638f19679a
model pythia-143000 EleutherAI/pythia-14m f1545025bb394553a7f4e547db0874886f05ef9c

# Arguments: name of the case, type, old model, new model, and optionally the
# prefix of the layers that are taken from the new model, instead of all layers
model_case() {
    local case=$WORK/cases/$1-$2 models=$WORK/downloads
    mkdir -p $case/old $case/new
    convert $models/$3.safetensors $2 $case/old/model.bin
    if [ -n "$5" ]; then
        convert $models/$3.safetensors $2 $case/new/model.bin $models/$4.safetensors $5
    else
        convert $models/$4.safetensors $2 $case/new/model.bin
    fi
    benchmark package model 1.0 $case/old $case
    benchmark package model 2.0 $case/new $case
    benchmark ground $case/model-1.0.nmfpack $case/model-2.0.nmfpack $case/deltas
}

for type in float32 float16 int8; do
    model_case model-last-layers $type segformer-base segformer-satellite decode_head
    model_case model-other-task-segformer $type segformer-base segformer-satellite
    model_case model-other-task-resnet $type resnet-base resnet-flowers
done
for type in float16 int8; do
    model_case model-little-further $type pythia-142000 pythia-143000
    model_case model-much-further $type pythia-100000 pythia-143000
done
```

### 5. Options of the delta

The second loop is for the updates between the versions of the NMF, and takes much longer than the first one.

```bash
for case in $WORK/cases/nmf-*; do
    benchmark ground-options $case/nmf-1.0.nmfpack $case/nmf-2.0.nmfpack $case/deltas-of-all-options
done
for update in $RELEASES/*-to-*; do
    versions=$(basename $update)
    benchmark ground-options $RELEASES/nmf-${versions%-to-*}.nmfpack $RELEASES/nmf-${versions#*-to-}.nmfpack $update/deltas-of-all-options
done
```

### 6. Package generation on board

The script below runs in a folder with `tools` and `cases`, on any computer with Java 21.
It generates each package four times, and prints the time of the first generation and the median of the next ones.
With `PREDICTED`, and for the updates between the versions of the NMF, it generates each package once.
The first one counts for a Supervisor, which usually generates one package and then nothing for months.
Java is then still slow, since it has not compiled the code yet.

```bash
cat > $WORK/board.sh <<'END'
#!/bin/bash
# The variable JAVA can have the path of another Java, and START can have a
# command before it, for example "nice -n 19" for the lowest priority.
# Arguments: heap limit, part of the benchmark, and its arguments
board() {
    $START ${JAVA:-java} -XX:+UseSerialGC -Xmx$1 -cp 'tools/*' \
        esa.mo.nmf.testbed.performance.delta.PackageDeltaBenchmark "${@:2}" 2>&1 | grep -v _JAVA_OPTIONS
}
N=NMF-SMALLEST-corrections-8 P=PREDICTED-SMALLEST-corrections-8 V=VCDIFF-SMALLEST-8

echo "== Time of every encoding"
for case in cases/*; do
    board 96m board $case/*-1.0.nmfpack $case/deltas/$N.nmfpack 4
    board 96m board $case/*-1.0.nmfpack $case/deltas/$P.nmfpack 1
    board 96m board $case/*-1.0.nmfpack $case/deltas/$V.nmfpack 4
done

echo "== Updates between the versions of the NMF"
for update in releases/*-to-*; do
    versions=$(basename $update)
    for delta in $N $P $V; do
        board 96m board releases/nmf-${versions%-to-*}.nmfpack $update/$delta.nmfpack 1
    done
done
board 96m board releases/nmf-4.0.nmfpack releases/stored/4.0-to-5.1/$N.nmfpack 1
board 96m board releases/nmf-5.0.nmfpack releases/stored/5.0-to-6.0/$N.nmfpack 1

echo "== Smallest heap"
large=cases/nmf-sqlite-large
for heap in 6m 8m; do
    board $heap board $large/nmf-1.0.nmfpack $large/deltas/$N.nmfpack 1
    board $heap board $large/nmf-1.0.nmfpack $large/deltas/$V.nmfpack 1
done
board 28m board $large/nmf-1.0.nmfpack $large/deltas/$P.nmfpack 1

echo "== Options of the Supervisor"
patch=cases/nmf-sqlite-patch
board 96m board-options $patch/nmf-1.0.nmfpack $patch/deltas/$N.nmfpack 3
echo "== Done"
END
```

On the PC, it is started with:

```bash
(cd $WORK && bash board.sh)
```

### 7. The same on a Raspberry Pi

The commands below are for a PC that can log in with a key.
The Raspberry Pi of this benchmark has a 32-bit system with Java 11, so a Java 21 runtime is copied into the folder of the benchmark, and nothing is installed.
Eclipse Temurin has no Java 21 for 32-bit ARM, so it is the one of BellSoft.
`START` gives the benchmark the lowest priority, so that other software on the Raspberry Pi is not slowed down.

```bash
PI=pi@<address>
JRE=bellsoft-jre21.0.13.1+5-linux-arm32-vfp-hflt.tar.gz
curl -fsSL -o $WORK/downloads/$JRE https://github.com/bell-sw/Liberica/releases/download/21.0.13.1+5/$JRE
echo "39faec9548f3912b12b011ec973b78765e5a29807008552409846eb7452142fd  $WORK/downloads/$JRE" | sha256sum -c

ssh $PI 'mkdir -p nmf-delta-benchmark/java'
ssh $PI 'tar xzf - -C nmf-delta-benchmark/java --strip-components=1' < $WORK/downloads/$JRE
(cd $WORK && tar cf - board.sh tools releases/nmf-*.nmfpack releases/{,stored/}*-to-*/*.nmfpack \
    cases/{nmf-*,model-last-layers-int8,model-little-further-int8}/{*-1.0.nmfpack,deltas}) |
    ssh $PI 'tar xf - -C nmf-delta-benchmark'
ssh $PI 'cd nmf-delta-benchmark; START="nice -n 19 ionice -c 3" JAVA=java/bin/java \
    nohup bash board.sh > results.txt 2>&1 < /dev/null &'
```

This takes about 55 minutes on a Raspberry Pi 3, of which 20 are for the updates between the versions of the NMF.
The results end with `== Done`:

```bash
scp $PI:nmf-delta-benchmark/results.txt $WORK
ssh $PI 'rm -r nmf-delta-benchmark'
```
