package com.spiceroute.feedback.payment;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "app.sslcommerz")
public class SslCommerzProperties {

    private boolean sandbox = true;
    private String storeId = "";
    private String storePassword = "";

    public boolean isSandbox() {
        return sandbox;
    }

    public void setSandbox(boolean sandbox) {
        this.sandbox = sandbox;
    }

    public String getStoreId() {
        return storeId;
    }

    public void setStoreId(String storeId) {
        this.storeId = storeId;
    }

    public String getStorePassword() {
        return storePassword;
    }

    public void setStorePassword(String storePassword) {
        this.storePassword = storePassword;
    }

    public String getBaseUrl() {
        return sandbox
                ? "https://sandbox.sslcommerz.com"
                : "https://securepay.sslcommerz.com";
    }

    public String getSessionApiUrl() {
        return getBaseUrl() + "/gwprocess/v4/api.php";
    }

    public String getValidationApiUrl() {
        return getBaseUrl() + "/validator/api/validationserverAPI.php";
    }

    public String getTransactionQueryApiUrl() {
        return getBaseUrl()
                + "/validator/api/merchantTransIDvalidationAPI.php";
    }

    public boolean isConfigured() {
        return storeId != null && !storeId.isBlank()
                && storePassword != null && !storePassword.isBlank();
    }
}
