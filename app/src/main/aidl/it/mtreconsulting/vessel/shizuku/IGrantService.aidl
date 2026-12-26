package it.mtreconsulting.vessel.shizuku;
interface IGrantService {
    void destroy() = 16777114;
    /** Grants the VM permissions to this app only. Returns an empty string on success. */
    String grantVmPermissions() = 1;
}
