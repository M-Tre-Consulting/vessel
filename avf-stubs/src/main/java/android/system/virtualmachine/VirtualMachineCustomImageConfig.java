package android.system.virtualmachine;
public class VirtualMachineCustomImageConfig {
    public static final class Disk {
        public static Disk RWDisk(String path) { throw new RuntimeException("stub"); }
        public static Disk RODisk(String path) { throw new RuntimeException("stub"); }
    }
    public static final class SharedPath {
        public SharedPath(String path, int hostUid, int hostGid, int guestUid, int guestGid, int mask, String tag, String socket, String socketPath) { throw new RuntimeException("stub"); }
        public SharedPath(String path, int hostUid, int hostGid, int guestUid, int guestGid, int mask, String tag, String socket, boolean appDomain, String socketPath) { throw new RuntimeException("stub"); }
    }
    public static final class GpuConfig {
        public static class Builder {
            public Builder setBackend(String v) { throw new RuntimeException("stub"); }
            public Builder setContextTypes(String[] v) { throw new RuntimeException("stub"); }
            public Builder setRendererUseEgl(Boolean v) { throw new RuntimeException("stub"); }
            public Builder setRendererUseGles(Boolean v) { throw new RuntimeException("stub"); }
            public Builder setRendererUseGlx(Boolean v) { throw new RuntimeException("stub"); }
            public Builder setRendererUseSurfaceless(Boolean v) { throw new RuntimeException("stub"); }
            public Builder setRendererUseVulkan(Boolean v) { throw new RuntimeException("stub"); }
            public GpuConfig build() { throw new RuntimeException("stub"); }
        }
    }
    public static final class Builder {
        public Builder setName(String v) { throw new RuntimeException("stub"); }
        public Builder setKernelPath(String v) { throw new RuntimeException("stub"); }
        public Builder setInitrdPath(String v) { throw new RuntimeException("stub"); }
        public Builder setBootloaderPath(String v) { throw new RuntimeException("stub"); }
        public Builder addDisk(Disk v) { throw new RuntimeException("stub"); }
        public Builder addSharedPath(SharedPath v) { throw new RuntimeException("stub"); }
        public Builder addParam(String v) { throw new RuntimeException("stub"); }
        public Builder setGpuConfig(GpuConfig v) { throw new RuntimeException("stub"); }
        public Builder useNetwork(boolean v) { throw new RuntimeException("stub"); }
        public VirtualMachineCustomImageConfig build() { throw new RuntimeException("stub"); }
    }
}
