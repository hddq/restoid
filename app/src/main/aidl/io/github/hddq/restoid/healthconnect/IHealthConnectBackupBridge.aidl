package io.github.hddq.restoid.healthconnect;

interface IHealthConnectBackupBridge {
    boolean isSupported(int userId);
    String exportToDirectory(String outputDirPath, int userId);
    String importFromDirectory(String inputDirPath, int userId);
    void cancelCurrentOperation();
}
