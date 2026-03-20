import asyncio
import json
import logging

from aiogram import Bot, Dispatcher, F, Router
from aiogram.filters import CommandObject, CommandStart
from aiogram.types import (
    CallbackQuery,
    InlineKeyboardButton,
    InlineKeyboardMarkup,
    KeyboardButton,
    Message,
    ReplyKeyboardMarkup,
    ReplyKeyboardRemove,
)

from app.config import settings
from app.redis_client import get_redis

logger = logging.getLogger(__name__)

bot = Bot(token=settings.telegram_bot_token)
dp = Dispatcher()
router = Router()
dp.include_router(router)

_polling_task: asyncio.Task | None = None


async def start_bot() -> None:
    global _polling_task
    if not settings.telegram_bot_token:
        logger.warning("TELEGRAM_BOT_TOKEN is not set — bot will not start")
        return
    _polling_task = asyncio.create_task(_run_polling())
    logger.info("Telegram bot polling started")


async def stop_bot() -> None:
    global _polling_task
    if _polling_task:
        _polling_task.cancel()
        try:
            await _polling_task
        except asyncio.CancelledError:
            pass
    await bot.session.close()


async def _run_polling() -> None:
    try:
        await dp.start_polling(bot)
    except asyncio.CancelledError:
        pass


# ---------------------------------------------------------------------------
# /start with deep-link  (e.g. /start auth_<session_token>)
# ---------------------------------------------------------------------------
@router.message(CommandStart())
async def cmd_start(message: Message, command: CommandObject) -> None:
    if not command.args or not command.args.startswith("auth_"):
        await message.answer(
            'Бот авторизации Портала "Геноцид советского народа".\n\n'
            "Для входа используйте ссылку на сайте портала."
        )
        return

    session_token = command.args[5:]
    r = get_redis()

    raw = await r.get(f"auth_session:{session_token}")
    if not raw:
        await message.answer("Сессия авторизации не найдена или истекла.")
        return

    session = json.loads(raw)
    if session.get("status") != "pending":
        await message.answer("Эта сессия авторизации уже использована.")
        return

    session["telegram_id"] = str(message.from_user.id)
    session["first_name"] = message.from_user.first_name or ""
    session["last_name"] = message.from_user.last_name or ""
    session["username"] = message.from_user.username or ""
    session["status"] = "confirming"
    await r.set(
        f"auth_session:{session_token}",
        json.dumps(session),
        ex=settings.session_ttl_seconds,
    )
    await r.set(
        f"user_session:{message.from_user.id}",
        session_token,
        ex=settings.session_ttl_seconds,
    )

    keyboard = InlineKeyboardMarkup(
        inline_keyboard=[
            [
                InlineKeyboardButton(
                    text="Подтвердить вход",
                    callback_data=f"confirm:{session_token}",
                )
            ]
        ]
    )

    await message.answer(
        'Для авторизации на Портале "Геноцид советского народа" '
        "подтвердите свой вход.",
        reply_markup=keyboard,
    )


# ---------------------------------------------------------------------------
# Inline-button «Подтвердить вход»
# ---------------------------------------------------------------------------
@router.callback_query(F.data.startswith("confirm:"))
async def on_confirm(callback: CallbackQuery) -> None:
    session_token = callback.data.split(":", 1)[1]
    r = get_redis()

    raw = await r.get(f"auth_session:{session_token}")
    if not raw:
        await callback.answer("Сессия истекла. Попробуйте снова.", show_alert=True)
        return

    session = json.loads(raw)
    if session.get("status") != "confirming":
        await callback.answer("Неверное состояние сессии.", show_alert=True)
        return

    session["status"] = "phone_requested"
    await r.set(
        f"auth_session:{session_token}",
        json.dumps(session),
        ex=settings.session_ttl_seconds,
    )

    keyboard = ReplyKeyboardMarkup(
        keyboard=[
            [KeyboardButton(text="Поделиться номером телефона", request_contact=True)]
        ],
        resize_keyboard=True,
        one_time_keyboard=True,
    )

    await callback.message.answer(
        "Для завершения авторизации поделитесь номером телефона.",
        reply_markup=keyboard,
    )
    await callback.answer()


# ---------------------------------------------------------------------------
# User shared their contact
# ---------------------------------------------------------------------------
@router.message(F.contact)
async def on_contact(message: Message) -> None:
    contact = message.contact

    if contact.user_id != message.from_user.id:
        await message.answer(
            "Пожалуйста, поделитесь своим собственным номером телефона."
        )
        return

    r = get_redis()
    session_token = await r.get(f"user_session:{message.from_user.id}")

    if not session_token:
        await message.answer(
            "Сессия авторизации не найдена. Начните процесс авторизации заново.",
            reply_markup=ReplyKeyboardRemove(),
        )
        return

    raw = await r.get(f"auth_session:{session_token}")
    if not raw:
        await message.answer(
            "Сессия авторизации истекла. Попробуйте снова.",
            reply_markup=ReplyKeyboardRemove(),
        )
        return

    session = json.loads(raw)
    session["phone_number"] = contact.phone_number
    session["status"] = "completed"
    await r.set(
        f"auth_session:{session_token}",
        json.dumps(session),
        ex=settings.session_ttl_seconds,
    )
    await r.delete(f"user_session:{message.from_user.id}")

    await message.answer(
        "Авторизация успешно завершена! Вернитесь на сайт — "
        "страница обновится автоматически.",
        reply_markup=ReplyKeyboardRemove(),
    )


# ---------------------------------------------------------------------------
# Fallback: user sends text instead of sharing contact
# ---------------------------------------------------------------------------
@router.message(F.text)
async def on_text_fallback(message: Message) -> None:
    r = get_redis()
    session_token = await r.get(f"user_session:{message.from_user.id}")
    if not session_token:
        return

    raw = await r.get(f"auth_session:{session_token}")
    if not raw:
        return

    session = json.loads(raw)
    if session.get("status") == "phone_requested":
        await message.answer(
            "Без подтверждения номера телефона авторизация невозможна.\n\n"
            "Нажмите кнопку «Поделиться номером телефона» ниже, "
            "или вы можете войти через другой сервис (VK, Яндекс, MAX)."
        )
