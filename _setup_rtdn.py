import glob, io, json, os, requests
from google.oauth2 import service_account

keys = sorted(glob.glob(os.path.expanduser(r'~\Downloads\github-actions-503320-*.json')))
sa = io.open(keys[-1], encoding='utf-8').read().strip()
creds = service_account.Credentials.from_service_account_info(
    json.loads(sa), scopes=['https://www.googleapis.com/auth/cloud-platform'])
creds.refresh(__import__('google.auth.transport.requests', fromlist=['Request']).Request())
token = creds.token
headers = {'Authorization': 'Bearer ' + token, 'Content-Type': 'application/json'}
project = 'github-actions-503320'
topic = f'projects/{project}/topics/sntp-rtdn'
sub = f'projects/{project}/subscriptions/sntp-rtdn-push'
secret = io.open(r'C:\Users\Administrator\AppData\Local\Temp\opencode\sntp-rtdn-secret.txt', encoding='utf-8').read().strip()
url = 'https://achhfcaxesujgglcjqdk.supabase.co/functions/v1/rtdn'

r = requests.put('https://pubsub.googleapis.com/v1/' + topic, headers=headers, timeout=60)
print('TOPIC', r.status_code, r.text[:300])

# IAM: Google Play publishes notifications to this topic.
policy = requests.get('https://pubsub.googleapis.com/v1/' + topic + ':getIamPolicy',
                      headers=headers, timeout=60).json()
bindings = policy.setdefault('bindings', [])
if not any(b.get('role') == 'roles/pubsub.publisher' and
           'google-play-developer-notifications@system.gserviceaccount.com' in b.get('members', [])
           for b in bindings):
    bindings.append({
        'role': 'roles/pubsub.publisher',
        'members': ['serviceAccount:google-play-developer-notifications@system.gserviceaccount.com'],
    })
r = requests.post('https://pubsub.googleapis.com/v1/' + topic + ':setIamPolicy',
                  headers=headers,
                  json={'policy': policy}, timeout=60)
print('IAM', r.status_code, r.text[:300])

body = {
    'topic': topic,
    'pushConfig': {
        'pushEndpoint': url,
        'headers': {'Authorization': 'Bearer ' + secret},
    },
    'ackDeadlineSeconds': 30,
}
r = requests.put('https://pubsub.googleapis.com/v1/' + sub, headers=headers, json=body, timeout=60)
print('SUB', r.status_code, r.text[:500])
