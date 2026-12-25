package io.github.hddq.restoid.privileged;

interface IPrivilegedBridge {
    void destroy() = 16777114;
    boolean hasLineageSettings() = 1;
    String exportSettings(String requestJson) = 2;
    String importSettings(String payloadJson) = 3;
    String exportWifiNetworks() = 4;
    String importWifiNetworks(String payloadJson) = 5;
    String setSmsWriteAccess(int userId, String packageName, boolean allowed) = 6;
    void cancelCurrentOperation() = 7;
    String allowRestrictedSettings(int userId, String packageName) = 8;
    String installPackage(in String[] createCommands, in ParcelFileDescriptor[] apks) = 9;
    String runCommand(String command) = 10;
    String exportNetworkPolicies(String requestJson) = 11;
    String importNetworkPolicy(String payloadJson) = 12;
    String installArchivedPackage(String payloadJson) = 13;
}
