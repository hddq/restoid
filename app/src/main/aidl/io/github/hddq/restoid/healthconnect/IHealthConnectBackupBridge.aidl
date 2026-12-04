package io.github.hddq.restoid.healthconnect;

interface IHealthConnectBackupBridge {
    boolean isRootProcess();
    boolean isSupported(int userId);
    String exportToDirectory(String outputDirPath, int userId);
    String exportToContentUri(String contentUriString, int userId);
    String importFromDirectory(String inputDirPath, int userId);
    String importFromContentUri(String contentUriString, int userId);
    void cancelCurrentOperation();
}
