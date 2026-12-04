from fastapi import Depends, HTTPException, Query, status
from pydantic import BaseModel, Field, field_validator
from sqlalchemy import func
from sqlmodel import Session, col, delete, select

from common.app_factory import create_app
from common.auth import CurrentUser, require_user
from common.db import get_session

from .models import FavoriteList, ListItem

app = create_app(
    title="Sightings · lists-service",
    description="Named favourite lists of sightings, private to each user.",
)

MAX_LISTS = 50


class ListIn(BaseModel):
    name: str = Field(min_length=1, max_length=40)

    @field_validator("name")
    @classmethod
    def not_blank(cls, value: str) -> str:
        if not value.strip():
            raise ValueError("Name is empty")
        return value.strip()


class ListSummary(BaseModel):
    id: int
    name: str
    item_count: int
    contains: bool | None = None  # only when ?sighting_id= is given (for the "save to list" picker)


class ListDetail(BaseModel):
    id: int
    name: str
    sighting_ids: list[int]  # newest first


def _own_list_or_404(session: Session, list_id: int, me: CurrentUser) -> FavoriteList:
    favorite = session.get(FavoriteList, list_id)
    # 404 (not 403) for other people's lists: don't reveal that they exist.
    if favorite is None or favorite.owner_id != me.id:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "List not found")
    return favorite


def _summary(session: Session, favorite: FavoriteList, sighting_id: int | None) -> ListSummary:
    count = session.exec(select(func.count()).select_from(ListItem).where(ListItem.list_id == favorite.id)).one()
    contains = None
    if sighting_id is not None:
        contains = session.get(ListItem, (favorite.id, sighting_id)) is not None
    return ListSummary(id=favorite.id, name=favorite.name, item_count=count, contains=contains)


@app.get("/lists", response_model=list[ListSummary], tags=["lists"])
def my_lists(
    sighting_id: int | None = Query(default=None, description="Mark which lists contain this sighting"),
    me: CurrentUser = Depends(require_user),
    session: Session = Depends(get_session),
) -> list[ListSummary]:
    rows = session.exec(select(FavoriteList).where(FavoriteList.owner_id == me.id).order_by(col(FavoriteList.name)))
    return [_summary(session, favorite, sighting_id) for favorite in rows]


@app.post("/lists", response_model=ListSummary, status_code=201, tags=["lists"])
def create_list(body: ListIn, me: CurrentUser = Depends(require_user), session: Session = Depends(get_session)):
    owned = session.exec(select(func.count()).select_from(FavoriteList).where(FavoriteList.owner_id == me.id)).one()
    if owned >= MAX_LISTS:
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, f"At most {MAX_LISTS} lists")
    duplicate = session.exec(
        select(FavoriteList).where(FavoriteList.owner_id == me.id, func.lower(FavoriteList.name) == body.name.lower())
    ).first()
    if duplicate is not None:
        raise HTTPException(status.HTTP_409_CONFLICT, "You already have a list with that name")
    favorite = FavoriteList(owner_id=me.id, name=body.name)
    session.add(favorite)
    session.commit()
    session.refresh(favorite)
    return _summary(session, favorite, None)


@app.get("/lists/{list_id}", response_model=ListDetail, tags=["lists"])
def get_list(list_id: int, me: CurrentUser = Depends(require_user), session: Session = Depends(get_session)):
    favorite = _own_list_or_404(session, list_id, me)
    ids = session.exec(
        select(ListItem.sighting_id).where(ListItem.list_id == list_id).order_by(col(ListItem.added_at).desc())
    ).all()
    return ListDetail(id=favorite.id, name=favorite.name, sighting_ids=list(ids))


@app.patch("/lists/{list_id}", response_model=ListSummary, tags=["lists"])
def rename_list(
    list_id: int, body: ListIn, me: CurrentUser = Depends(require_user), session: Session = Depends(get_session)
):
    favorite = _own_list_or_404(session, list_id, me)
    favorite.name = body.name
    session.add(favorite)
    session.commit()
    session.refresh(favorite)
    return _summary(session, favorite, None)


@app.delete("/lists/{list_id}", status_code=204, tags=["lists"])
def delete_list(list_id: int, me: CurrentUser = Depends(require_user), session: Session = Depends(get_session)):
    favorite = _own_list_or_404(session, list_id, me)
    session.exec(delete(ListItem).where(ListItem.list_id == list_id))
    session.delete(favorite)
    session.commit()


@app.put("/lists/{list_id}/items/{sighting_id}", status_code=204, tags=["items"])
def add_item(
    list_id: int, sighting_id: int, me: CurrentUser = Depends(require_user), session: Session = Depends(get_session)
):
    _own_list_or_404(session, list_id, me)
    if session.get(ListItem, (list_id, sighting_id)) is None:
        session.add(ListItem(list_id=list_id, sighting_id=sighting_id))
        session.commit()


@app.delete("/lists/{list_id}/items/{sighting_id}", status_code=204, tags=["items"])
def remove_item(
    list_id: int, sighting_id: int, me: CurrentUser = Depends(require_user), session: Session = Depends(get_session)
):
    _own_list_or_404(session, list_id, me)
    item = session.get(ListItem, (list_id, sighting_id))
    if item is not None:
        session.delete(item)
        session.commit()
