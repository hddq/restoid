package io.github.hddq.restoid.work

import android.util.Log
import com.topjohnwu.superuser.Shell
import io.github.hddq.restoid.util.DeviceUtils
import io.github.hddq.restoid.util.shellQuote
import java.io.File

private const val PRIVATE_PRESERVED_ENTRIES_EXCLUDE_CLAUSE = " ! -name 'cache' ! -name 'code_cache' ! -name 'lib'"

/**
 * Empties `cache` and `code_cache` but keeps the folders, which installd created with the app's cache GID.
 * Restore never runs `pm clear` (it would delete the app's Keystore keys), so stale cache is removed here instead.
 */
internal fun buildAppCacheContentsClearCommand(destination: String): String {
    val cacheDirs = listOf("cache", "code_cache").joinToString(" ") { shellQuote("${destination.trimEnd('/')}/$it") }
    return "for d in $cacheDirs; do if [ -d \"\$d\" ] && [ ! -L \"\$d\" ]; then find \"\$d\" -mindepth 1 -maxdepth 1 -exec rm -rf '{}' '+'; fi; done"
}

internal fun buildAppDataClearCommand(
    destination: String,
    isPrivateAppData: Boolean,
    includeNoBackupData: Boolean = false
): String {
    val excludeClause = if (isPrivateAppData) {
        PRIVATE_PRESERVED_ENTRIES_EXCLUDE_CLAUSE + if (!includeNoBackupData) " ! -name 'no_backup'" else ""
    } else {
        ""
    }
    return "find ${shellQuote(destination)} -mindepth 1 -maxdepth 1$excludeClause -exec rm -rf '{}' '+'"
}

internal fun buildAppDataCopyCommand(
    sourcePath: String,
    destination: String,
    isPrivateAppData: Boolean,
    includeNoBackupData: Boolean = false
): String {
    if (!isPrivateAppData) {
        return "find ${shellQuote(sourcePath)} -mindepth 1 -maxdepth 1 -exec sh -c " +
            "'d=\$1; shift; cp -a -- \"\$@\" \"\$d\"' _ ${shellQuote(destination)} '{}' '+'"
    }
    val trimmedSource = sourcePath.trimEnd('/')
    val sharedPrefsDir = shellQuote("$trimmedSource/shared_prefs")
    val gmsAppIdPath = shellQuote("$trimmedSource/shared_prefs/com.google.android.gms.appid.xml")
    val gmsAppIdBackupPath = shellQuote("$trimmedSource/shared_prefs/com.google.android.gms.appid.xml.bak")
    val excludeClause = PRIVATE_PRESERVED_ENTRIES_EXCLUDE_CLAUSE +
        if (!includeNoBackupData) " ! -name 'no_backup'" else ""
    val removeStagedGmsAppId =
        "if [ ! -L $sharedPrefsDir ] && [ -d $sharedPrefsDir ]; then " +
            "for f in $gmsAppIdPath $gmsAppIdBackupPath; do " +
            "if [ -f \"\$f\" ] || [ -L \"\$f\" ]; then rm -f \"\$f\"; fi; " +
            "done; " +
        "fi"
    // Staging lives on /data (same filesystem as /data/user and /data/user_de): use atomic mv with
    // per-item cp -a fallback if rename fails across filesystems or partially.
    val moveWithFallback =
        "find ${shellQuote(sourcePath)} -mindepth 1 -maxdepth 1$excludeClause -exec sh -c " +
            "'d=\$1; shift; if ! mv -f -- \"\$@\" \"\$d\" 2>/dev/null; then " +
            "for item in \"\$@\"; do if [ -e \"\$item\" ] || [ -L \"\$item\" ]; then cp -a -- \"\$item\" \"\$d\" || exit 1; fi; done; " +
            "fi' _ ${shellQuote(destination)} '{}' '+'"
    return "$removeStagedGmsAppId; $moveWithFallback"
}

internal const val APP_DATA_RESTORE_OK_MARKER = "__RESTOID_DATA_OK__"
internal const val APP_DATA_RESTORE_FAIL_MARKER = "__RESTOID_DATA_FAIL__"
internal const val APP_DATA_RESTORE_OWNER_ERR_MARKER = "__RESTOID_DATA_ERR_OWNER__"

internal data class AppDataRestoreMapping(
    val sourcePath: String,
    val destinationPath: String,
    val isPrivateAppData: Boolean
)

internal fun buildBatchedAppDataRestoreCommand(
    packageName: String,
    currentUserId: Int,
    ownerStatTarget: String,
    mappings: List<AppDataRestoreMapping>,
    includeNoBackupData: Boolean = false
): String {
    val quotedOwnerTarget = shellQuote(ownerStatTarget)
    val quotedPkg = shellQuote(packageName)
    return buildString {
        append("owner=\$(stat -c '%u:%g' ").append(quotedOwnerTarget).append(" 2>/dev/null)\n")
        append("if [ -z \"\$owner\" ]; then\n")
        append("  echo '").append(APP_DATA_RESTORE_OWNER_ERR_MARKER).append("'\n")
        append("else\n")
        append("  uid=\${owner%%:*}\n")
        append("  am force-stop --user ").append(currentUserId).append(' ').append(quotedPkg).append(" >/dev/null 2>&1\n")
        append("  ok=1\n")
        for (mapping in mappings) {
            val quotedSrc = shellQuote(mapping.sourcePath)
            val quotedDest = shellQuote(mapping.destinationPath)
            append("  if [ -e ").append(quotedSrc).append(" ]; then\n")
            append("    mkdir -p ").append(quotedDest).append('\n')
            if (mapping.isPrivateAppData) {
                append("    restorecon -F ").append(quotedDest).append(" >/dev/null 2>&1\n")
                append("    ctx=\$(stat -c '%C' ").append(quotedDest).append(" 2>/dev/null) || ctx=''\n")
                append("    if ").append(buildAppDataClearCommand(mapping.destinationPath, isPrivateAppData = true, includeNoBackupData = includeNoBackupData))
                    .append(" && ").append(buildAppCacheContentsClearCommand(mapping.destinationPath))
                    .append(" && { ").append(buildAppDataCopyCommand(mapping.sourcePath, mapping.destinationPath, isPrivateAppData = true, includeNoBackupData = includeNoBackupData))
                    .append("; }; then\n")
                append("      if ! chown \"\$owner\" ").append(quotedDest)
                    .append(" || ! find ").append(quotedDest).append(" -mindepth 1 -maxdepth 1").append(PRIVATE_PRESERVED_ENTRIES_EXCLUDE_CLAUSE)
                    .append(" -exec chown -hR \"\$owner\" '{}' '+'; then ok=0; fi\n")
                append("      if [ -n \"\$ctx\" ]; then\n")
                append("        if ! chcon -h \"\$ctx\" ").append(quotedDest)
                    .append(" || ! find ").append(quotedDest).append(" -mindepth 1 -maxdepth 1").append(PRIVATE_PRESERVED_ENTRIES_EXCLUDE_CLAUSE)
                    .append(" -exec chcon -h -R \"\$ctx\" '{}' '+'; then ok=0; fi\n")
                append("      else\n")
                append("        if ! restorecon -F ").append(quotedDest)
                    .append(" || ! find ").append(quotedDest).append(" -mindepth 1 -maxdepth 1").append(PRIVATE_PRESERVED_ENTRIES_EXCLUDE_CLAUSE)
                    .append(" -exec restorecon -RF '{}' '+'; then ok=0; fi\n")
                append("      fi\n")
                append("    else\n")
                append("      ok=0\n")
                append("    fi\n")
            } else {
                append("    if ").append(buildAppDataClearCommand(mapping.destinationPath, isPrivateAppData = false, includeNoBackupData = includeNoBackupData))
                    .append(" && ").append(buildAppDataCopyCommand(mapping.sourcePath, mapping.destinationPath, isPrivateAppData = false, includeNoBackupData = includeNoBackupData))
                    .append("; then\n")
                val parentDir = File(mapping.destinationPath).parentFile?.absolutePath
                if (parentDir != null) {
                    append("      pgid=\$(stat -c '%g' ").append(shellQuote(parentDir)).append(" 2>/dev/null) || pgid=''\n")
                    append("      if [ -n \"\$pgid\" ]; then\n")
                    append("        if ! chown -R \"\$uid:\$pgid\" ").append(quotedDest).append("; then ok=0; fi\n")
                    append("      fi\n")
                }
                append("      dctx=\$(stat -c '%C' ").append(quotedDest).append(" 2>/dev/null) || dctx=''\n")
                append("      dtype=\${dctx#*:*:}; dtype=\${dtype%%:*}\n")
                append("      if [ \"\$dtype\" != 'fuse' ]; then\n")
                append("        if ! restorecon -RF ").append(quotedDest).append("; then ok=0; fi\n")
                append("      fi\n")
                append("    else\n")
                append("      ok=0\n")
                append("    fi\n")
            }
            append("  fi\n")
        }
        append("  if [ \"\$ok\" -eq 1 ]; then echo '").append(APP_DATA_RESTORE_OK_MARKER)
            .append("'; else echo '").append(APP_DATA_RESTORE_FAIL_MARKER).append("'; fi\n")
        append("fi")
    }
}

internal fun buildPrivateAppDataChownCommand(
    destination: String,
    owner: String
): String {
    val quotedDest = shellQuote(destination)
    val quotedOwner = shellQuote(owner)
    return "chown $quotedOwner $quotedDest && find $quotedDest -mindepth 1 -maxdepth 1$PRIVATE_PRESERVED_ENTRIES_EXCLUDE_CLAUSE -exec chown -hR $quotedOwner '{}' '+'"
}

internal fun buildPrivateAppDataRelabelCommand(
    destination: String,
    destinationContext: String?
): String {
    val quotedDest = shellQuote(destination)
    return if (destinationContext != null) {
        val quotedContext = shellQuote(destinationContext)
        "chcon -h $quotedContext $quotedDest && find $quotedDest -mindepth 1 -maxdepth 1$PRIVATE_PRESERVED_ENTRIES_EXCLUDE_CLAUSE -exec chcon -h -R $quotedContext '{}' '+'"
    } else {
        "restorecon -F $quotedDest && find $quotedDest -mindepth 1 -maxdepth 1$PRIVATE_PRESERVED_ENTRIES_EXCLUDE_CLAUSE -exec restorecon -RF '{}' '+'"
    }
}

private fun ceDataPath(userId: Int, packageName: String) = "/data/user/$userId/$packageName"

private fun deDataPath(userId: Int, packageName: String) = "/data/user_de/$userId/$packageName"

private fun externalDataPath(userId: Int, packageName: String) = "/storage/emulated/$userId/Android/data/$packageName"

private fun obbPath(userId: Int, packageName: String) = "/storage/emulated/$userId/Android/obb/$packageName"

private fun mediaPath(userId: Int, packageName: String) = "/storage/emulated/$userId/Android/media/$packageName"

/** Without root we write OBBs through the ext_obb_rw group, so the owning app needs world read access to them. */
private fun restoreObbWithoutRoot(
    packageName: String,
    tempRestoreDir: File,
    stagedAppDirsIndex: StagedAppDirsIndex?
): Boolean {
    val source = stagedAppDirsIndex?.obbByPackage?.get(packageName)
        ?: findRestoredExternalPackageDir(tempRestoreDir, "obb", packageName)
        ?: return true
    val destination = shellQuote(obbPath(DeviceUtils.currentUserId(), packageName))
    return Shell.cmd(
        "mkdir -p $destination && find $destination -mindepth 1 -maxdepth 1 -exec rm -rf '{}' '+' && " +
            "cp -r ${shellQuote(source.absolutePath)}/. $destination/ && " +
            "find $destination -user ${android.os.Process.myUid()} -exec chmod g+rwX,o+rX '{}' '+'"
    ).exec().isSuccess
}

internal fun moveRestoredDataAndFixPerms(
    packageName: String,
    tempRestoreDir: File,
    types: RestoreTypeSelection,
    stagedAppDirsIndex: StagedAppDirsIndex? = null
): Boolean {
    if (!Shell.getShell().isRoot) return !types.obb || restoreObbWithoutRoot(packageName, tempRestoreDir, stagedAppDirsIndex)

    val currentUserId = DeviceUtils.currentUserId()
    val includeNoBackupData = types.noBackupData
    val targetDestination = ceDataPath(currentUserId, packageName)
    val deDestination = deDataPath(currentUserId, packageName)
    val externalDestination = externalDataPath(currentUserId, packageName)
    val mediaDestination = mediaPath(currentUserId, packageName)

    val dataMappings = mutableListOf<AppDataRestoreMapping>()
    if (types.data) {
        val source = if (stagedAppDirsIndex != null) {
            stagedAppDirsIndex.legacyDataByPackage[packageName]
                ?: stagedAppDirsIndex.userDataByPackage[packageName]
        } else {
            val legacySource = File(tempRestoreDir, "data/data/$packageName")
            if (Shell.cmd("[ -e ${shellQuote(legacySource.absolutePath)} ]").exec().isSuccess) {
                legacySource
            } else {
                findRestoredProfilePackageDir(tempRestoreDir, "data/user", 2, packageName)
            }
        }
        source?.let { dataMappings.add(AppDataRestoreMapping(it.absolutePath, targetDestination, isPrivateAppData = true)) }
    }
    if (types.deviceProtectedData) {
        val source = if (stagedAppDirsIndex != null) {
            stagedAppDirsIndex.userDeDataByPackage[packageName]
        } else {
            findRestoredProfilePackageDir(tempRestoreDir, "data/user_de", 2, packageName)
        }
        source?.let { dataMappings.add(AppDataRestoreMapping(it.absolutePath, deDestination, isPrivateAppData = true)) }
    }
    if (types.externalData) {
        val source = if (stagedAppDirsIndex != null) {
            stagedAppDirsIndex.externalDataByPackage[packageName]
        } else {
            findRestoredExternalPackageDir(tempRestoreDir, "data", packageName)
        }
        source?.let { dataMappings.add(AppDataRestoreMapping(it.absolutePath, externalDestination, isPrivateAppData = false)) }
    }
    if (types.obb) {
        val source = if (stagedAppDirsIndex != null) {
            stagedAppDirsIndex.obbByPackage[packageName]
        } else {
            findRestoredExternalPackageDir(tempRestoreDir, "obb", packageName)
        }
        source?.let { dataMappings.add(AppDataRestoreMapping(it.absolutePath, obbPath(currentUserId, packageName), isPrivateAppData = false)) }
    }
    if (types.media) {
        val source = if (stagedAppDirsIndex != null) {
            stagedAppDirsIndex.mediaByPackage[packageName]
        } else {
            findRestoredExternalPackageDir(tempRestoreDir, "media", packageName)
        }
        source?.let { dataMappings.add(AppDataRestoreMapping(it.absolutePath, mediaDestination, isPrivateAppData = false)) }
    }

    // No `pm clear`: it deletes the app's Android Keystore keys, which makes restored data encrypted with them unreadable.
    val script = buildBatchedAppDataRestoreCommand(
        packageName = packageName,
        currentUserId = currentUserId,
        ownerStatTarget = targetDestination,
        mappings = dataMappings,
        includeNoBackupData = includeNoBackupData
    )
    val result = Shell.cmd(script).exec()
    val succeeded = result.isSuccess && result.out.any { it.trim() == APP_DATA_RESTORE_OK_MARKER }
    if (!succeeded) {
        Log.w(
            "RestoreOperationRunner",
            "Failed to restore data for $packageName (code=${result.code}): ${(result.err + result.out).joinToString(" ").trim()}"
        )
    }
    return succeeded
}

private fun findRestoredProfilePackageDir(
    tempRestoreDir: File,
    rootRelativePath: String,
    packageDepth: Int,
    packageName: String
): File? {
    val root = File(tempRestoreDir, rootRelativePath)
    if (Shell.cmd("[ -d ${shellQuote(root.absolutePath)} ]").exec().isSuccess.not()) return null

    val findResult = Shell.cmd(
        "find ${shellQuote(root.absolutePath)} -mindepth $packageDepth -maxdepth $packageDepth -type d -name ${shellQuote(packageName)}"
    ).exec()
    return if (findResult.isSuccess) {
        findResult.out.firstOrNull()?.trim()?.takeIf { it.isNotEmpty() }?.let { File(it) }
    } else {
        null
    }
}

private fun findRestoredExternalPackageDir(
    tempRestoreDir: File,
    androidDirName: String,
    packageName: String
): File? {
    val root = File(tempRestoreDir, "storage/emulated")
    if (Shell.cmd("[ -d ${shellQuote(root.absolutePath)} ]").exec().isSuccess.not()) return null

    val pathPattern = "*/Android/$androidDirName/$packageName"
    val findResult = Shell.cmd(
        "find ${shellQuote(root.absolutePath)} -mindepth 4 -maxdepth 4 -type d -path ${shellQuote(pathPattern)}"
    ).exec()
    return if (findResult.isSuccess) {
        findResult.out.firstOrNull()?.trim()?.takeIf { it.isNotEmpty() }?.let { File(it) }
    } else {
        null
    }
}
