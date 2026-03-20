import json

from fastapi import APIRouter, HTTPException
from pydantic import BaseModel

from app.config import settings
from app.redis_client import get_redis

router = APIRouter()


class CreateSessionRequest(BaseModel):
    session_token: str


class SessionStatusResponse(BaseModel):
    status: str
    telegram_id: str | None = None
    first_name: str | None = None
    last_name: str | None = None
    phone_number: str | None = None
    username: str | None = None


@router.post("/session")
async def create_session(req: CreateSessionRequest) -> dict:
    r = get_redis()
    session_data = {
        "status": "pending",
        "session_token": req.session_token,
    }
    await r.set(
        f"auth_session:{req.session_token}",
        json.dumps(session_data),
        ex=settings.session_ttl_seconds,
    )
    return {"ok": True}


@router.get("/status/{session_token}")
async def get_status(session_token: str) -> SessionStatusResponse:
    r = get_redis()
    raw = await r.get(f"auth_session:{session_token}")

    if not raw:
        return SessionStatusResponse(status="expired")

    data = json.loads(raw)
    return SessionStatusResponse(
        status=data.get("status", "pending"),
        telegram_id=data.get("telegram_id"),
        first_name=data.get("first_name"),
        last_name=data.get("last_name"),
        phone_number=data.get("phone_number"),
        username=data.get("username"),
    )
