package com.nutomic.syncthingandroid.http;


import android.content.Context;
import android.net.Uri;
import androidx.annotation.Nullable;
import android.util.Log;

import com.android.volley.AuthFailureError;
import com.android.volley.DefaultRetryPolicy;
import com.android.volley.NetworkResponse;
import com.android.volley.RequestQueue;
import com.android.volley.Response;
import com.android.volley.VolleyError;
import com.android.volley.toolbox.BasicNetwork;
import com.android.volley.toolbox.HttpHeaderParser;
import com.android.volley.toolbox.NoCache;
import com.android.volley.ExecutorDelivery;
import com.android.volley.toolbox.HurlStack;
import com.android.volley.toolbox.StringRequest;
import com.google.common.base.Optional;
import com.google.common.collect.ImmutableMap;

import com.nutomic.syncthingandroid.service.AppPrefs;
import com.nutomic.syncthingandroid.service.Constants;

import local.escale.syncthing.SyncthingThread;

import java.io.File;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.security.KeyManagementException;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Locale;
import java.util.Map;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;

public abstract class ApiRequest {

    private static final String TAG = "ApiRequest";

    private Boolean ENABLE_VERBOSE_LOG = false;

    /**
     * The name of the HTTP header used for the syncthing API key.
     */
    private static final String HEADER_API_KEY = "X-API-Key";

    public interface OnSuccessListener {
        void onSuccess(String result);
    }

    public interface OnErrorListener {
        void onError(VolleyError error);
    }

    private static RequestQueue sVolleyQueue;

    private RequestQueue getVolleyQueue() {
        if (sVolleyQueue == null) {
            // Escale: replies come back on Syncthing's own thread, not on the launcher's main thread.
            sVolleyQueue = new RequestQueue(new NoCache(), new BasicNetwork(new NetworkStack()), 4,
                    new ExecutorDelivery(SyncthingThread.handler()));
            sVolleyQueue.start();
        }
        return sVolleyQueue;
    }

    private final Context mContext;
    private final URL mUrl;
    private final String mPath;
    private final String mApiKey;

    ApiRequest(Context context, URL url, String path, String apiKey) {
        mContext = context;
        mUrl           = url;
        mPath          = path;
        mApiKey        = apiKey;
        ENABLE_VERBOSE_LOG = AppPrefs.getPrefVerboseLog(context);
    }

    Uri buildUri(Map<String, String> params) {
        Uri.Builder uriBuilder = Uri.parse(mUrl.toString())
                .buildUpon()
                .path(mPath);
        for (Map.Entry<String, String> entry : params.entrySet()) {
            uriBuilder.appendQueryParameter(entry.getKey(), entry.getValue());
        }
        return uriBuilder.build();
    }

    /**
     * Opens the connection, then returns success status and response string.
     */
    void connect(int requestMethod, Uri uri, @Nullable String requestBody,
                 @Nullable OnSuccessListener listener, @Nullable OnErrorListener errorListener) {
        /*
        if (ENABLE_VERBOSE_LOG) {
            Log.v(TAG, "Performing request to " + uri.toString());
        }
        */
        StringRequest request = new StringRequest(requestMethod, uri.toString(), reply -> {
            if (listener != null) {
                listener.onSuccess(reply);
            }
        }, error -> {
            if (errorListener != null) {
                errorListener.onError(error);
            } else {
                int statusCode = 0;
                if (error.networkResponse != null) {
                    statusCode = error.networkResponse.statusCode;
                }
                Log.w(TAG, "Request to " + uri + " failed, code=" + statusCode + ", msg=" + error.getMessage());
            }
        }) {
            @Override
            public Map<String, String> getHeaders() throws AuthFailureError {
                return ImmutableMap.of(HEADER_API_KEY, mApiKey);
            }

            @Override
            public byte[] getBody() throws AuthFailureError {
                return Optional.fromNullable(requestBody).transform(String::getBytes).orNull();
            }

            @Override
            protected Response<String> parseNetworkResponse(NetworkResponse response) {
                Charset charset = StandardCharsets.ISO_8859_1; // Volley default
                Map<String, String> headers = response.headers;

                if (headers != null) {
                    // explicit charset
                    String parsedCharset = HttpHeaderParser.parseCharset(headers, null);
                    if (parsedCharset != null) {
                        charset = Charset.forName(parsedCharset);
                    }
                    // application/json without charset → UTF-8
                    else {
                        String contentType = headers.get("Content-Type");
                        if (contentType != null &&
                                contentType.toLowerCase(Locale.US).startsWith("application/json")) {
                            charset = StandardCharsets.UTF_8;
                        }
                    }
                }

                String parsed = new String(response.data, charset);
                return Response.success(parsed, HttpHeaderParser.parseCacheHeaders(response));
            }
        };

        // Some requests seem to be slow or fail, make sure this doesn't break the app
        // (eg if an event request fails, new event requests won't be triggered).
        request.setRetryPolicy(new DefaultRetryPolicy(5000, 5,
                DefaultRetryPolicy.DEFAULT_BACKOFF_MULT));
        getVolleyQueue().add(request);
    }

    /**
     * Extends {@link HurlStack}, uses {@link #getSslSocketFactory()} and disables hostname
     * verification.
     */
    private class NetworkStack extends HurlStack {

        public NetworkStack() {
            super(null, getSslSocketFactory());
        }
        @Override
        protected HttpURLConnection createConnection(URL url) throws IOException {
            if (mUrl.toString().startsWith("https://")) {
                HttpsURLConnection connection = (HttpsURLConnection) super.createConnection(url);
                connection.setHostnameVerifier((hostname, session) -> true);
                return connection;
            }
            return super.createConnection(url);
        }
    }

    private SSLSocketFactory getSslSocketFactory() {
        try {
            SSLContext sslContext = SSLContext.getInstance("TLS");
            File httpsCertPath = Constants.getHttpsCertFile(mContext);
            sslContext.init(null, new TrustManager[]{new SyncthingTrustManager(httpsCertPath)},
                    new SecureRandom());
            return sslContext.getSocketFactory();
        } catch (NoSuchAlgorithmException | KeyManagementException e) {
            Log.w(TAG, e);
            return null;
        }
    }
}
