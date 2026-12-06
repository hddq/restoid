package io.github.hddq.restoid.privileged;

interface IPrivilegedBridge {
    boolean hasLineageSettings();
    String exportSettings(String requestJson);
    String importSettings(String payloadJson);
    String exportWifiNetworks();
    String importWifiNetworks(String payloadJson);
    String getDefaultSmsApp(int userId);
    String setDefaultSmsApp(int userId, String packageName);
    String removeDefaultSmsApp(int userId, String packageName);
    void cancelCurrentOperation();
}
