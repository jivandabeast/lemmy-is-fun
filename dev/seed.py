"""Fills the test server: two users, a community, posts, nested comments, a mention and a message."""
import json, time, urllib.error, urllib.request

API = "http://127.0.0.1:8536/api/v3/"
PASSWORD = "lif-test-only"


def call(method, path, token=None, **body):
    headers = {"Content-Type": "application/json"}
    if token:
        headers["Authorization"] = "Bearer " + token
    data = json.dumps(body).encode() if body else None
    try:
        return json.load(urllib.request.urlopen(urllib.request.Request(API + path, data, headers, method=method), timeout=20))
    except urllib.error.HTTPError as e:
        raise SystemExit(f"{method} {path}: {e.code} {e.read().decode()}")


for _ in range(60):
    try:
        urllib.request.urlopen(API + "site", timeout=2)
        break
    except OSError:
        time.sleep(1)

tester = call("POST", "user/login", username_or_email="tester", password=PASSWORD)["jwt"]
call("PUT", "site", tester, registration_mode="Open", rate_limit_register=99, rate_limit_comment=999,
     rate_limit_post=999, rate_limit_message=9999)
other = call("POST", "user/register", username="other", password=PASSWORD, password_verify=PASSWORD, show_nsfw=False)["jwt"]
community = call("POST", "community", tester, name="testing", title="Testing")["community_view"]["community"]["id"]

mine = call("POST", "post", tester, name="A post by tester", community_id=community, body="Some **text** to edit.")["post_view"]["post"]["id"]
theirs = call("POST", "post", other, name="A link by other", community_id=community, url="https://example.com/page")["post_view"]["post"]["id"]
for n in range(1, 6):
    call("POST", "post", other, name=f"Filler post {n}", community_id=community, body="Nothing here.")
top = call("POST", "comment", tester, post_id=theirs, content="First comment, by tester")["comment_view"]["comment"]["id"]
call("POST", "comment", other, post_id=theirs, content="Second comment, by other")
call("POST", "comment", other, post_id=theirs, parent_id=top, content="A reply to tester's comment")
call("POST", "comment", other, post_id=mine, content="A reply to tester's post")
call("POST", "comment", other, post_id=theirs, content="Hello @tester@localhost:8536, this is a mention")
me = call("GET", "user?username=tester", other)["person_view"]["person"]["id"]
call("POST", "private_message", other, content="A private message", recipient_id=me)
print("Test server is ready at localhost:8536")
