package io.github.hddq.restoid.privileged;

interface IPrivilegedBridge {
    boolean hasLineageSettings();
    String exportSettings(String requestJson);
    String importSettings(String payloadJson);
    String exportWifiNetworks();
    String importWifiNetworks(String payloadJson);
    String setSmsWriteAccess(int userId, String packageName, boolean allowed);
    void cancelCurrentOperation();
    String allowRestrictedSettings(int userId, String packageName);
    String installPackage(in String[] createCommands, in ParcelFileDescriptor[] apks);
    String runCommand(String command);
    ParcelFileDescriptor packDirectory(String parent, String name);
    String unpackDirectory(String destination, int ownerUid, in ParcelFileDescriptor archive);
}
