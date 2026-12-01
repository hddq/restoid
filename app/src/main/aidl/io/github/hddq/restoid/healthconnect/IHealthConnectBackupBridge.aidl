package io.github.hddq.restoid.healthconnect;

interface IHealthConnectBackupBridge {
    boolean isSupported();
    String exportToDirectory(String outputDirPath);
    String importFromDirectory(String inputDirPath);
    void cancelCurrentOperation();
}
