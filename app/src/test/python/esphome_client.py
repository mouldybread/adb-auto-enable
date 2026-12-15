"""Connects the real aioesphomeapi client to the ESPHome server under test.

Usage: esphome_client.py HOST PORT MODE [BASE64_KEY], where MODE is info, entities or controls.
Prints one JSON object. A failure shows up as a traceback and a non-zero exit status.

With a BASE64_KEY the client talks encrypted (Noise, as Home Assistant does); without one it
talks plaintext. Two failures are an expected result in the tests and are printed instead of
raised: {"error": "InvalidEncryptionKeyAPIError"} when the key is wrong, and
{"error": "RequiresEncryptionAPIError"} when the device wants encryption and no key was given.
Every other failure is a traceback.

MODE info: connects and reads the device info.
MODE entities: also lists the entities, subscribes to the states and waits two seconds for
them, then presses the button run_setup.
MODE controls: lists the entities and reads the states (the server has the controls on), then
sends every control command: the switch port_switching set to off, the number target_port set
to 7777 and then to 5555.5 (a fraction, which the server must refuse), and the three buttons
switch_port, find_port and request_permission. It waits for the states that come back and
prints them as states_after. run_setup is not pressed.

Written for aioesphomeapi 46.34.0, the version the CI job pins:
  APIClient(address, port, password=None, *, client_info=..., noise_psk=None)
  await connect(on_stop=None, login=False, log_errors=True)
"""
import asyncio
import json
import sys

import aioesphomeapi


async def maybe_await(value):
    if asyncio.iscoroutine(value):
        await value


def describe(entity):
    info = {
        "object_id": entity.object_id,
        "name": entity.name,
        "type": type(entity).__name__,
        "category": int(entity.entity_category),
        "disabled_by_default": bool(getattr(entity, "disabled_by_default", False)),
    }
    if type(entity).__name__ == "NumberInfo":
        info["min_value"] = float(entity.min_value)
        info["max_value"] = float(entity.max_value)
        info["step"] = float(entity.step)
    return info


async def run(host, port, mode, key):
    client = aioesphomeapi.APIClient(
        host, port, None, client_info="adb-auto-enable-interop", noise_psk=key)
    try:
        await client.connect(login=False)
    except aioesphomeapi.InvalidEncryptionKeyAPIError:
        return {"error": "InvalidEncryptionKeyAPIError"}
    except aioesphomeapi.RequiresEncryptionAPIError:
        return {"error": "RequiresEncryptionAPIError"}
    try:
        info = await client.device_info()
        result = {
            "name": info.name,
            "mac_address": info.mac_address,
            "esphome_version": info.esphome_version,
            "model": info.model,
            "manufacturer": info.manufacturer,
            "friendly_name": info.friendly_name,
            "api_encryption_supported": bool(info.api_encryption_supported),
            "encrypted": key is not None,
        }
        version = client.api_version
        if version is not None:
            result["api_version"] = [version.major, version.minor]
        else:
            result["api_version"] = None
        if mode in ("entities", "controls"):
            entities, services = await client.list_entities_services()
            result["services"] = len(services)
            result["entities"] = [describe(entity) for entity in entities]
            by_key = {entity.key: entity for entity in entities}
            by_id = {entity.object_id: entity for entity in entities}
            states = {}

            def on_state(state):
                entity = by_key.get(state.key)
                if entity is None:
                    return
                value = state.state
                if isinstance(value, float):
                    value = float(value)
                states[entity.object_id] = {
                    "state": value,
                    "missing": bool(getattr(state, "missing_state", False)),
                }

            client.subscribe_states(on_state)
            await asyncio.sleep(2)
            result["states"] = dict(states)

            if mode == "entities":
                result["button_pressed"] = False
                for entity in entities:
                    if type(entity).__name__ == "ButtonInfo" and entity.object_id == "run_setup":
                        await maybe_await(client.button_command(entity.key))
                        result["button_pressed"] = True
                await asyncio.sleep(1)
            else:
                await maybe_await(client.switch_command(by_id["port_switching"].key, False))
                await maybe_await(client.number_command(by_id["target_port"].key, 7777.0))
                await maybe_await(client.number_command(by_id["target_port"].key, 5555.5))
                for object_id in ("switch_port", "find_port", "request_permission"):
                    await maybe_await(client.button_command(by_id[object_id].key))
                await asyncio.sleep(2)
                result["states_after"] = dict(states)
    finally:
        await client.disconnect()
    return result


def main():
    host = sys.argv[1]
    port = int(sys.argv[2])
    mode = sys.argv[3]
    key = sys.argv[4] if len(sys.argv) > 4 and sys.argv[4] else None
    result = asyncio.run(asyncio.wait_for(run(host, port, mode, key), timeout=30))
    print(json.dumps(result))


if __name__ == "__main__":
    main()
