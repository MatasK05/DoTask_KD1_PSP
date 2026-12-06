package lt.dotask.mobile;

import com.google.gson.JsonParser;
import java.io.IOException;
import okhttp3.OkHttpClient;
import retrofit2.Call;
import retrofit2.Retrofit;
import retrofit2.Response;
import retrofit2.converter.gson.GsonConverterFactory;

final class ServerConnection {
    private static final OkHttpClient HTTP = new OkHttpClient();

    static DoTaskApi api(String token, String workspace, boolean personalPlan) {
        var client = HTTP.newBuilder().addInterceptor(chain -> {
            var request = chain.request().newBuilder();
            if (token != null) request.header("Authorization", "Bearer " + token);
            if (workspace != null) request.header("X-Workspace", workspace);
            if (personalPlan) request.header("X-Plan-View", "personal");
            return chain.proceed(request.build());
        }).build();
        return new Retrofit.Builder().baseUrl(BuildConfig.API_BASE_URL).client(client)
                .addConverterFactory(GsonConverterFactory.create()).build().create(DoTaskApi.class);
    }

    static class Rejected extends IOException {
        final int status;
        Rejected(int status, String message) { super(message); this.status = status; }
    }

    static <T> T read(Call<T> call) throws IOException {
        T body = checked(call.execute()).body();
        if (body == null) throw new IOException("Tuščias serverio atsakymas.");
        return body;
    }

    static Void readEmpty(Call<?> call) throws IOException {
        checked(call.execute());
        return null;
    }

    private static <T> Response<T> checked(Response<T> response) throws IOException {
        if (response.isSuccessful()) return response;
        String message = "Serveris negalėjo įvykdyti veiksmo (HTTP " + response.code() + ").";
        try (var body = response.errorBody()) {
            if (body != null) message = JsonParser.parseString(body.string()).getAsJsonObject().get("message").getAsString();
        } catch (RuntimeException ignored) { /* Ne JSON atsakymui paliekamas HTTP kodas. */ }
        throw new Rejected(response.code(), message);
    }
}
