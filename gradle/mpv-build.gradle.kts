import groovy.json.JsonSlurper
import org.gradle.api.file.ArchiveOperations
import org.gradle.api.file.FileSystemOperations
import org.gradle.api.file.RelativePath
import javax.inject.Inject

val mpvLockFile = rootProject.file("mpv-build.lock.json")
val mpvAndroidLock = run {
    @Suppress("UNCHECKED_CAST")
    val lock = JsonSlurper().parse(mpvLockFile) as Map<String, Any?>
    @Suppress("UNCHECKED_CAST")
    ((lock["artifacts"] as? Map<String, Any?>)?.get("android") as? Map<String, Any?>)
        ?: throw GradleException("$mpvLockFile is missing artifacts.android")
}

@Suppress("UNCHECKED_CAST")
val mpvAarLock = mpvAndroidLock["aar"] as? Map<String, String>
    ?: throw GradleException("$mpvLockFile is missing artifacts.android.aar")
val mpvAssetBase = mpvAndroidLock["assetBase"] as? String
    ?: throw GradleException("$mpvLockFile is missing artifacts.android.assetBase")
val mpvAarKey = mpvAarLock.getValue("key")
val mpvAarChecksum = mpvAarLock.getValue("checksum")
val mpvVerificationFile = rootProject.file("gradle/verification-metadata.xml")
if (!mpvVerificationFile.isFile || !mpvVerificationFile.readText().contains("<sha256 value=\"$mpvAarChecksum\"")) {
    throw GradleException("$mpvVerificationFile does not verify mpv-android against $mpvLockFile")
}

val mpvAarDependency = "edde746:mpv-android:$mpvAarKey@aar"
val mpvLibcxxDir = layout.buildDirectory.dir("mpv-android/libcxx")
extra["mpvAarDependency"] = mpvAarDependency
extra["mpvLibcxxDir"] = mpvLibcxxDir.get().asFile

repositories {
    exclusiveContent {
        forRepository {
            ivy {
                name = "mpv-build"
                url = uri(mpvAssetBase)
                patternLayout { artifact("[artifact]-[revision].[ext]") }
                metadataSources { artifact() }
            }
        }
        filter { includeModule("edde746", "mpv-android") }
    }
}

val mpvAarNatives = configurations.create("mpvAarNatives") {
    isCanBeConsumed = false
    isCanBeResolved = true
}

dependencies {
    add(mpvAarNatives.name, mpvAarDependency)
}

abstract class ExtractMpvLibcxxTask : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val aarFiles: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @get:Inject
    abstract val archiveOperations: ArchiveOperations

    @get:Inject
    abstract val fileSystemOperations: FileSystemOperations

    @TaskAction
    fun extract() {
        val aar = aarFiles.singleFile
        fileSystemOperations.sync {
            from(archiveOperations.zipTree(aar)) {
                include("jni/*/libc++_shared.so")
                eachFile {
                    relativePath = RelativePath(true, *relativePath.segments.drop(1).toTypedArray())
                }
            }
            includeEmptyDirs = false
            into(outputDir)
        }
        val expectedAbis = listOf("arm64-v8a", "armeabi-v7a", "x86", "x86_64")
        val missing = expectedAbis.filterNot { abi ->
            outputDir.get().asFile.resolve("$abi/libc++_shared.so").isFile
        }
        if (missing.isNotEmpty()) {
            throw GradleException("mpv-android AAR is missing libc++_shared.so for: ${missing.joinToString()}")
        }
    }
}

val extractMpvLibcxx = tasks.register<ExtractMpvLibcxxTask>("extractMpvLibcxx") {
    aarFiles.from(mpvAarNatives)
    outputDir.set(mpvLibcxxDir)
}

tasks.matching { it.name.startsWith("merge") && it.name.endsWith("JniLibFolders") }.configureEach {
    dependsOn(extractMpvLibcxx)
}
