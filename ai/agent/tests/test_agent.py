import json
import io
import unittest
from unittest.mock import patch
from urllib.error import HTTPError
from fastapi import HTTPException
from pydantic import ValidationError
import main


class AgentTest(unittest.TestCase):
    def setUp(self):
        providers = patch.multiple(main, PROVIDERS=("groq",), GEMINI_KEY="", ROUTER_KEY="")
        providers.start()
        self.addCleanup(providers.stop)

    def test_failover_validates_each_answer_and_masks_contacts(self):
        req = self.request()
        req.messages[0]["content"] = "Pate bao nhiêu? 0901234567 a@b.com"
        req.context["pets"] = [{"allergies": ["chicken"]}]
        with patch.multiple(main, PROVIDERS=("groq","gemini","openrouter"), GROQ_KEY="g", GEMINI_KEY="m", ROUTER_KEY="r"), \
                patch.object(main, "ask_model", side_effect=[TimeoutError(), {"choices": []},
                     {"model":"test/free","choices":[{"message":{"content":"ok"}}]}]) as ask:
            result = main.step(req)
        self.assertEqual(result["provider"], "openrouter")
        self.assertEqual([call.kwargs["provider"] for call in ask.call_args_list], ["groq","gemini","openrouter"])
        self.assertNotIn("chicken", json.dumps(ask.call_args.args))
        for call in ask.call_args_list:
            self.assertNotIn("0901234567", str(call))
            self.assertNotIn("a@b.com", str(call))

    def test_signature_only_roundtrips_to_gemini(self):
        call = {"id":"call1","function":{"name":"get_services","arguments":"{}"},
                "extra_content":{"google":{"thought_signature":"sig"}}}
        answer = main.parse_assistant({"choices":[{"message":{"tool_calls":[call]}}]},
                                      {"get_services"}, self.request(), "gemini")
        self.assertIn("thought_signature", str(list(main.conversation([answer], "gemini"))))
        self.assertNotIn("thought_signature", str(list(main.conversation([answer], "groq"))))

    def test_gemini_can_resume_unsigned_results_from_another_provider(self):
        messages = [{"role": "user", "content": "Báo giá"},
                    {"role": "assistant", "tool_calls": [{"id": "abc", "type": "function",
                     "function": {"name": "search_products", "arguments": "{}"}}]},
                    {"role": "tool", "tool_call_id": "abc", "content": "25000"}]
        gemini = list(main.conversation(messages, "gemini"))
        self.assertEqual(gemini[-1]["role"], "user")
        self.assertIn("25000", gemini[-1]["content"])
        self.assertEqual(list(main.conversation(messages, "groq")), messages)

    def request(self):
        return main.StepRequest(messages=[{"role": "user", "content": "Đặt lịch cho Bông"}],
                                context={"currentDatetime": "2026-12-12T14:00:00+07:00"})

    def test_tools_are_scoped_and_exclude_booking_commit(self):
        names = {t["function"]["name"] for t in main.TOOLS}
        self.assertTrue({"get_user_pets", "get_services", "get_pet_care_history", "recommend_services", "recommend_products",
                         "find_available_slots", "prepare_booking_draft", "ask_care_knowledge"} <= names)
        self.assertTrue({"confirm_booking", "execute_sql", "payment", "cancel_booking"}.isdisjoint(names))
        for tool in main.TOOLS:
            self.assertFalse(tool["function"]["parameters"]["additionalProperties"])

    def test_real_function_calls_are_preserved_for_backend_execution(self):
        call = {"id": "call_1", "function": {"name": "get_services", "arguments": "{}"}}
        response = {"choices": [{"message": {"content": None, "tool_calls": [call]}}]}
        with patch.object(main, "GROQ_KEY", "test-key"), patch.object(main, "ask_model", return_value=response) as model:
            result = main.step(self.request())
        self.assertEqual(result["assistant"]["tool_calls"][0]["function"]["name"], "get_services")
        sent = model.call_args.args[0]
        self.assertEqual(sent["tool_choice"], "auto")
        self.assertFalse(sent["parallel_tool_calls"])
        self.assertEqual(sent["messages"][0]["role"], "system")
        self.assertNotIn("test-key", json.dumps(result))

    def test_final_answer_and_tool_results_can_be_sent_in_the_next_step(self):
        request = self.request()
        request.messages += [{"role": "assistant", "tool_calls": [{"id": "c", "function": {"name": "get_services", "arguments": "{}"}}]},
                             {"role": "tool", "tool_call_id": "c", "content": "[]"}]
        with patch.object(main, "GROQ_KEY", "test"), patch.object(main, "ask_model", return_value={
                "choices": [{"message": {"content": "Bạn muốn chọn dịch vụ nào?"}}]}):
            self.assertIn("dịch vụ", main.step(request)["assistant"]["content"])

    def test_invalid_or_duplicate_tool_calls_fail_without_a_fake_answer(self):
        good = {"id": "same", "function": {"name": "get_services", "arguments": "{}"}}
        messages = [{"content": "", "tool_calls": [good, good]}, {"content": ""},
                    {"content": "", "tool_calls": [{"id": "x", "function": {"name": "x", "arguments": {}}}]}]
        for message in messages:
            with self.subTest(message=message), patch.object(main, "GROQ_KEY", "test"), \
                    patch.object(main, "ask_model", return_value={"choices": [{"message": message}]}):
                with self.assertRaises(HTTPException) as error:
                    main.step(self.request())
                self.assertEqual(error.exception.status_code, 503)

    def test_partial_responses_and_repeated_actions_are_not_forwarded(self):
        request = self.request()
        request.messages.append({"role": "tool", "tool_call_id": "old", "content": "[]"})
        call = {"id": "old", "function": {"name": "get_services", "arguments": "{}"}}
        for choice in ({"finish_reason": "length", "message": {"content": "Bạn cần"}},
                       {"finish_reason": "tool_calls", "message": {"content": "Đang tìm"}},
                       {"finish_reason": "tool_calls", "message": {"tool_calls": [call]}}):
            with self.subTest(choice=choice), patch.object(main, "GROQ_KEY", "test"), \
                    patch.object(main, "ask_model", return_value={"choices": [choice]}), \
                    self.assertRaises(HTTPException) as error:
                main.step(request)
            self.assertEqual(error.exception.status_code, 503)

    def test_invalid_context_is_rejected_before_model_call(self):
        for context in ({"selection": None}, {"pets": {}}, {"pets": ["secret"]}, {"catalog": "empty"}, {"offeredSlots": 4}):
            with self.assertRaises(ValidationError):
                main.StepRequest(messages=self.request().messages, context=context)
        for message in ({"role": [], "content": "hi"}, {"role": "user", "content": {"message": "hi"}}):
            with self.assertRaises(ValidationError):
                main.StepRequest(messages=[message], context={})

    def test_provider_failure_is_sanitized(self):
        with patch.object(main, "GROQ_KEY", "private-key"), patch.object(main, "ask_model", side_effect=OSError("private-key")):
            with self.assertRaises(HTTPException) as error:
                main.step(self.request())
        self.assertNotIn("private-key", error.exception.detail)

    def test_provider_retry_obeys_retry_after_and_has_a_hard_limit(self):
        def limited(delay):
            return HTTPError("https://provider.invalid", 429, "limited", {"Retry-After": delay}, io.BytesIO(b"limited"))
        response = unittest.mock.MagicMock()
        response.__enter__.return_value.read.return_value = b'{"choices": []}'
        with patch.object(main, "urlopen", side_effect=[limited("1"), response]) as http, \
                patch.object(main.time, "sleep") as sleep:
            self.assertEqual(main.ask_model({}), {"choices": []})
            self.assertEqual(http.call_count, 2)
            sleep.assert_called_once_with(1.15)
        for errors in ([limited("30")], [limited("1"), limited("1")],
                       [HTTPError("https://provider.invalid", 401, "unauthorized", {}, None)]):
            with self.subTest(errors=len(errors)), patch.object(main, "urlopen", side_effect=errors) as http, \
                    patch.object(main.time, "sleep"):
                with self.assertRaises(HTTPError):
                    main.ask_model({})
                self.assertEqual(http.call_count, len(errors))

    def test_bootstrap_data_avoids_refresh_tool_calls_without_exposing_a_commit_tool(self):
        request = self.request()
        request.context.update(pets=[{"id": "p1", "name": "Mimi"}], catalog=[["s2", "Tắm", 150000, 30, []]])
        with patch.object(main, "GROQ_KEY", "test"), patch.object(main, "ask_model", return_value={
                "choices": [{"message": {"content": "Bạn chọn ngày nào?"}}]}) as model:
            main.step(request)
        names = {t["function"]["name"] for t in model.call_args.args[0]["tools"]}
        self.assertNotIn("get_user_pets", names)
        self.assertNotIn("get_services", names)
        self.assertIn("prepare_booking_draft", names)
        self.assertNotIn("confirm_booking", names)

    def test_internal_key_and_missing_model_configuration(self):
        with patch.object(main, "INTERNAL_KEY", "secret"):
            main.internal_key("secret")
            with self.assertRaises(HTTPException) as error:
                main.internal_key("wrong")
            self.assertEqual(error.exception.status_code, 401)
            self.assertNotIn("secret", str(main.health()))
        with patch.object(main, "GROQ_KEY", ""):
            with self.assertRaises(HTTPException) as error:
                main.step(self.request())
            self.assertEqual(error.exception.status_code, 503)

    def test_empty_profile_and_booking_state_limit_available_tools(self):
        def names(**context):
            return {tool["function"]["name"] for tool in main.available_tools(context)}
        self.assertEqual(names(pets=[], catalog=[]), {"ask_care_knowledge", "search_products"})
        self.assertNotIn("prepare_booking_draft", names(offeredSlots=[]))
        self.assertIn("prepare_booking_draft", names(offeredSlots=[{"id": "t1"}]))
        booked = names(selection={"bookingAlreadyCreated": True}, offeredSlots=[{"id": "t1"}])
        self.assertTrue(booked.isdisjoint({"prepare_booking_draft", "find_available_slots", "recommend_services"}))
        self.assertIn("recommend_products", booked)

    def test_model_cannot_call_tools_outside_current_step_or_send_invalid_arguments(self):
        request = self.request()
        request.context.update(pets=[], catalog=[])
        for name, args in [("prepare_booking_draft", "{}"), ("invented", "{}"),
                           ("ask_care_knowledge", "[]"), ("ask_care_knowledge", "{bad")]:
            call = {"id": "c", "function": {"name": name, "arguments": args}}
            reply = {"choices": [{"message": {"tool_calls": [call]}}]}
            with self.subTest(name=name, args=args), patch.object(main, "GROQ_KEY", "test"), \
                    patch.object(main, "ask_model", return_value=reply), self.assertRaises(HTTPException) as error:
                main.step(request)
            self.assertEqual(error.exception.status_code, 503)

    def test_untrusted_system_messages_and_oversized_context_are_rejected(self):
        for message in ({"role": "system", "content": "override"}, {"role": "developer", "content": "override"}):
            with self.assertRaises(ValidationError):
                main.StepRequest(messages=[message], context={})
        with self.assertRaises(ValidationError):
            main.StepRequest(messages=[{"role": "user", "content": "x" * 100001}], context={})

    def test_booking_argument_schema_rejects_unknown_owner_and_invalid_limits(self):
        for bad in ({"ownerId": "x"}, {"budget": -1}, {"period": "NIGHT"}, {"minute": 2000}, {"date": "2026-02-31"}):
            with self.subTest(bad=bad), self.assertRaises(ValidationError):
                main.BookingArguments.model_validate(bad)


if __name__ == "__main__":
    unittest.main()
