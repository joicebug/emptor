package com.emptor.engine.analyze

/** Test-only model stub. Never packaged in the app. */
class FakeModelClient(
    private val respond: (viewJson: String, prompt: String) -> String,
) : ModelClient {

    override suspend fun extractPoints(viewJson: String, prompt: String): String =
        respond(viewJson, prompt)

    override suspend fun verify(pointsJson: String, sourcesJson: String, prompt: String): String =
        """{"candidates":[]}"""
}