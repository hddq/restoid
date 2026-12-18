package io.github.hddq.restoid.healthconnect;

interface IHealthConnectBackupBridge {
    void destroy() = 16777114;
    boolean isRootProcess() = 1;
    boolean isSupported(int userId) = 2;
    String exportToDirectory(String outputDirPath, int userId) = 3;
    String exportToContentUri(String contentUriString, int userId) = 4;
    String importFromDirectory(String inputDirPath, int userId) = 5;
    String importFromContentUri(String contentUriString, int userId) = 6;
    void cancelCurrentOperation() = 7;
}
