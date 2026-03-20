from pydantic_settings import BaseSettings


class Settings(BaseSettings):
    telegram_bot_token: str = ""
    redis_url: str = "redis://redis:6379"
    cors_origins: str = "http://localhost:8080"
    session_ttl_seconds: int = 900  # 15 minutes

    model_config = {"env_file": ".env"}


settings = Settings()
