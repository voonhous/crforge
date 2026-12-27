"""The adapter base (``crforge_env.adapters``): binding, the hidden-field check and provenance.

No JVM: the registry is the committed snapshot and the blocks are synthetic numpy arrays.
"""

from __future__ import annotations

import json
import re
from pathlib import Path

import numpy as np
import pytest

from crforge_env.adapters import Adapter, HiddenFieldError, provenance, require_fair
from crforge_env.adapters.v4 import V4Adapter
from crforge_env.fields import FieldView, Registry, RegistryVersionError, UndeclaredFieldError

SNAPSHOT = Path(__file__).parent / "data" / "fields_v1.json"


class ElixirLead(Adapter):
    """The example: the seat's elixir lead over the enemy as the seat counts the enemy's elixir.

    It reads two plain-named seat fields, so it reads only what the seat is shown.
    """

    name = "elixir_lead"
    registry_version = "1.0"
    reads = ("own.elixir", "enemy.elixir")
    outputs = {"lead": ((), np.dtype(np.int32))}  # noqa: RUF012

    def observe(self, fields: FieldView, seat: int) -> dict[str, np.ndarray]:
        lead = fields["own.elixir"][:, seat] - fields["enemy.elixir"][:, seat]
        return {"lead": lead.astype(np.int32)}


class TrueElixirLead(ElixirLead):
    """The same lead on the enemy's true elixir: a hidden field, so not a fair input."""

    name = "true_elixir_lead"
    reads = ("own.elixir", "enemy.elixir.true")

    def observe(self, fields: FieldView, seat: int) -> dict[str, np.ndarray]:
        lead = fields["own.elixir"][:, seat] - fields["enemy.elixir.true"][:, seat]
        return {"lead": lead.astype(np.int32)}


class Peeking(ElixirLead):
    """Declares the fair fields but reads a hidden one: the view refuses it."""

    name = "peeking"

    def observe(self, fields: FieldView, seat: int) -> dict[str, np.ndarray]:
        return {"lead": fields["enemy.elixir.true"][:, seat]}


class TrueHitPoints(Adapter):
    """Every entity's true hit points, health bar shown or not: a hidden field."""

    name = "true_hp"
    registry_version = "1.0"
    reads = ("entity.hp.true",)
    outputs = {"hp": ((256,), np.dtype(np.int32))}  # noqa: RUF012

    def observe(self, fields: FieldView, seat: int) -> dict[str, np.ndarray]:
        return {"hp": fields["entity.hp.true"].copy()}


@pytest.fixture(scope="module")
def registry() -> Registry:
    return Registry.from_file(SNAPSHOT)


def elixir_block(registry: Registry) -> np.ndarray:
    """Two environments: own elixir per seat, the enemy's elixir as each seat counts it."""
    block = np.zeros((2, registry.ints), dtype=np.int32)
    views = registry.views(block)
    views["own.elixir"][:] = [[50_000, 30_000], [10_000, 100_000]]
    views["enemy.elixir"][:] = [[20_000, 40_000], [90_000, 0]]
    return block


def test_the_example_adapter_reads_its_declared_fields(registry):
    adapter = ElixirLead()
    adapter.bind(registry)
    assert adapter.registry is registry
    assert adapter.hidden_fields == ()
    assert not adapter.hidden
    block = elixir_block(registry)
    fields = registry.view(block, adapter.reads)
    np.testing.assert_array_equal(adapter.observe(fields, 0)["lead"], [30_000, -80_000])
    np.testing.assert_array_equal(adapter.observe(fields, 1)["lead"], [-10_000, 100_000])
    out = adapter.observe(adapter.view(block), 0)["lead"]
    shape, dtype = adapter.outputs["lead"]
    assert out.shape == (block.shape[0], *shape)
    assert out.dtype == dtype
    adapter.reset(np.array([True, False]), 0)  # the default reset does nothing


def test_an_adapter_on_a_hidden_field_says_so(registry):
    adapter = TrueElixirLead()
    adapter.bind(registry)
    assert adapter.hidden_fields == ("enemy.elixir.true",)
    assert adapter.hidden
    block = elixir_block(registry)
    # The true elixir is the other seat's own elixir.
    np.testing.assert_array_equal(
        adapter.observe(adapter.view(block), 0)["lead"], [20_000, -90_000]
    )


def test_reading_an_undeclared_field_is_refused(registry):
    adapter = Peeking()
    adapter.bind(registry)
    assert not adapter.hidden
    with pytest.raises(UndeclaredFieldError, match=r"enemy\.elixir\.true.*not declared"):
        adapter.observe(adapter.view(elixir_block(registry)), 0)


def later_minor(registry) -> str:
    """The minor version after the registry's own: one no bump of the snapshot catches up with."""
    major, minor = registry.version.split(".")
    return f"{major}.{int(minor) + 1}"


def test_bind_checks_the_version_and_every_read(registry):
    class Newer(ElixirLead):
        registry_version = later_minor(registry)

    with pytest.raises(RegistryVersionError):
        Newer().bind(registry)

    class OtherMajor(ElixirLead):
        registry_version = "2.0"

    with pytest.raises(RegistryVersionError):
        OtherMajor().bind(registry)

    class Missing(ElixirLead):
        name = "missing"
        reads = ("own.elixir", "own.mana", "enemy.mana")

    with pytest.raises(ValueError, match=r"missing.*own\.mana.*enemy\.mana"):
        Missing().bind(registry)


def test_an_unbound_adapter_refuses_the_hidden_question():
    with pytest.raises(RuntimeError, match="bind"):
        _ = ElixirLead().hidden_fields
    with pytest.raises(RuntimeError, match="bind"):
        ElixirLead().view(np.zeros((1, 1), dtype=np.int32))


def test_an_adapter_needs_observe():
    class Empty(Adapter):
        name = "empty"
        registry_version = "1.0"
        reads = ()
        outputs = {}  # noqa: RUF012

    with pytest.raises(TypeError):
        Empty()


def test_require_fair_names_the_adapter_and_its_hidden_fields(registry):
    fair, unfair = ElixirLead(), TrueElixirLead()
    fair.bind(registry)
    unfair.bind(registry)
    require_fair(fair)
    require_fair()
    with pytest.raises(HiddenFieldError) as raised:
        require_fair(fair, unfair)
    message = str(raised.value)
    assert "true_elixir_lead" in message
    assert "enemy.elixir.true" in message
    assert message.count("elixir_lead:") == 1  # the fair adapter is not named
    assert issubclass(HiddenFieldError, ValueError)


def test_the_v4_adapter_plays_fair_and_an_adapter_on_true_hit_points_does_not(registry):
    v4, true_hp = V4Adapter(), TrueHitPoints()
    v4.bind(registry)
    true_hp.bind(registry)
    assert registry.field("entity.hp").tag == "seat"
    assert registry.field("entity.hp.true").tag == "hidden"
    require_fair(v4)
    with pytest.raises(HiddenFieldError, match=r"true_hp: entity\.hp\.true"):
        require_fair(v4, true_hp)
    record = provenance({"policy": [v4], "critic": [v4, true_hp]}, registry)
    policy, critic = record["roles"]["policy"], record["roles"]["critic"]
    assert policy["adapters"] == ["v4"]
    assert policy["reads"] == sorted(v4.reads) and "entity.hp" in policy["reads"]
    assert policy["hidden"] is False and policy["hidden_fields"] == []
    assert critic["hidden"] is True and critic["hidden_fields"] == ["entity.hp.true"]


def test_provenance_is_json_and_deterministic(registry):
    fair, unfair = ElixirLead(), TrueElixirLead()
    fair.bind(registry)
    unfair.bind(registry)
    record = provenance({"opponent": [unfair], "learner": [fair]}, registry)
    assert record == {
        "registry": "1.2",
        "roles": {
            "learner": {
                "adapters": ["elixir_lead"],
                "reads": ["enemy.elixir", "own.elixir"],
                "hidden": False,
                "hidden_fields": [],
            },
            "opponent": {
                "adapters": ["true_elixir_lead"],
                "reads": ["enemy.elixir.true", "own.elixir"],
                "hidden": True,
                "hidden_fields": ["enemy.elixir.true"],
            },
        },
    }
    assert list(record["roles"]) == ["learner", "opponent"]
    assert json.loads(json.dumps(record)) == record
    again = provenance({"learner": [fair], "opponent": [unfair]}, registry)
    assert json.dumps(again) == json.dumps(record)
    both = provenance({"teacher": [unfair, fair]}, registry)["roles"]["teacher"]
    assert both["adapters"] == ["true_elixir_lead", "elixir_lead"]
    assert both["reads"] == ["enemy.elixir", "enemy.elixir.true", "own.elixir"]
    assert both["hidden_fields"] == ["enemy.elixir.true"]


def test_provenance_refuses_a_read_the_registry_lacks(registry):
    class Missing(ElixirLead):
        name = "missing"
        reads = ("own.mana",)

    missing = ElixirLead()
    missing.bind(registry)
    missing.name = "missing"
    missing.reads = ("own.mana",)  # changed after binding
    with pytest.raises(ValueError, match=r"missing.*own\.mana"):
        provenance({"learner": [missing]}, registry)


def test_provenance_refuses_an_adapter_not_bound(registry):
    # An adapter may work out its reads at bind (the v4 adapter does): unbound, its record would
    # be empty and say it read nothing hidden.
    with pytest.raises(ValueError, match=r"v4.*not bound"):
        provenance({"policy": [V4Adapter()]}, registry)


def test_provenance_refuses_an_adapter_bound_to_another_registry_version(registry):
    node = json.loads(SNAPSHOT.read_text())
    node["version"] = later_minor(registry)
    other = Registry.from_metadata(node)
    lead = ElixirLead()
    lead.bind(other)
    versions = re.escape(node["version"]) + ".*" + re.escape(registry.version)
    with pytest.raises(ValueError, match="elixir_lead.*" + versions):
        provenance({"policy": [lead]}, registry)
