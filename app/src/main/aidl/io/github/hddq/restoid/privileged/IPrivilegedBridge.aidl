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
}
