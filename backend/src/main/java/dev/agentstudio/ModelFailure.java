package dev.agentstudio;

import com.openai.errors.OpenAIServiceException;
import java.io.IOException;
import java.net.SocketTimeoutException;

/** Report actionable errors without echoing provider payloads, headers or prompts. */
final class ModelFailure extends IllegalStateException {
    private ModelFailure(String model, String reason) {
        super(model + " · " + reason);
    }

    static ModelFailure describe(String model, RuntimeException error) {
        String fallback = "Échec de l’exécution ou réponse incompatible avec le format attendu.";
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof ModelFailure nested) return nested;
            if (cause instanceof OpenAIServiceException api) {
                String reason = switch (api.statusCode()) {
                    case 401 -> "Clé OpenAI refusée. Vérifiez la clé de cette session.";
                    case 403, 404 -> "Modèle indisponible ou non autorisé pour ce projet OpenAI.";
                    case 429 -> "insufficient_quota".equals(api.code().orElse(""))
                            ? "Quota OpenAI épuisé. Vérifiez le solde et la facturation du projet."
                            : "Limite OpenAI atteinte. Vérifiez le quota ou réessayez plus tard.";
                    case 400, 422 -> "OpenAI a refusé la configuration de la requête.";
                    default -> "Service OpenAI indisponible.";
                };
                return new ModelFailure(model, reason + " (HTTP " + api.statusCode() + ")");
            }
            if (cause instanceof SocketTimeoutException) return new ModelFailure(model, "Délai de réponse dépassé.");
            if (cause instanceof IOException) fallback = "Impossible de joindre OpenAI. Vérifiez la connexion du serveur.";
        }
        return new ModelFailure(model, fallback);
    }
}
