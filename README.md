# eXo Matrix addon
This addon allows to integrate Matrix as the chat server.

## Configuration
- **meeds.matrix.server.url**: The URL of the matrix (Synapse) server
- **meeds.matrix.user.name**: the username of the account used to interact with Matrix API.
- **meeds.matrix.server.name**: The Matrix server name, it may be retrieved from the server domain, but useful in case of development with local Matrix server
- **meeds.matrix.shared_secret_registration**: The shared registration token that will be used for creating new user accounts, it takes the value of the property **registration_shared_secret** that could be found inside the _homeserver.yaml_ configuration file of the Matrix/Synapse server
- **meeds.matrix.user.display.name** : the display name of the user used to interact with Matrix API
- **meeds.matrix.jwt.secret** : the secret that will be used to generate the JWT tokens sent to Matrix for authenticating users
- **meeds.matrix.username.prefix** : This is the prefix that will be added to usernames that are composed of digits only. The default value is the letter **u**


## Create a user on Matrix server

Create a new system user using the following commands :
1- Open a bash session on the Matrix docker container, in our case the container name is **matrix-synapse-1**
 ```bash 
 docker exec -it matrix-synapse-1 bash
 ```
2- Create a new user with the **register_new_matrix_user** and when prompt, answer yes to make him an admin
```bash
 register_new_matrix_user -a -u exo -p exo -c /data/homeserver.yaml
```

## Enable Email in user accounts
To enable the registration of new users and add emails to their accounts, it is needed to add the following properties to the _homeserver.yaml_ configuration file.
- **enable_3pid_changes** to true, to enable updating user email
- **email** to configure SMTP and email notification
  Here is a sample configuration
```yaml
enable_3pid_changes: true
email:
  smtp_host: mail.acme.com
  smtp_port: 25
  force_tls: false
  require_transport_security: false
  enable_tls: false
  notif_from: "Your Friendly %(app)s homeserver <noreply@example.com>"
  app_name: eXo Matrix Chat # Name of the server that will appear in notifications
  enable_notifs: true
  notif_for_new_users: true
  client_base_url: "http://localhost/riot" # URL to the Matrix client (Element)
  validation_token_lifetime: 15m
  invite_client_location: https://app.element.io

  subjects:
    message_from_person_in_room: "[%(app)s] You have a message on %(app)s from %(person)s in the %(room)s room..."
    message_from_person: "[%(app)s] You have a message on %(app)s from %(person)s..."
    messages_from_person: "[%(app)s] You have messages on %(app)s from %(person)s..."
    messages_in_room: "[%(app)s] You have messages on %(app)s in the %(room)s room..."
    messages_in_room_and_others: "[%(app)s] You have messages on %(app)s in the %(room)s room and others..."
    messages_from_person_and_others: "[%(app)s] You have messages on %(app)s from %(person)s and others..."
    invite_from_person_to_room: "[%(app)s] %(person)s has invited you to join the %(room)s room on %(app)s..."
    invite_from_person: "[%(app)s] %(person)s has invited you to chat on %(app)s..."
    password_reset: "[%(server_name)s] Password reset"
    email_validation: "[%(server_name)s] Validate your email"

```

## Link a space to a Matrix room
This is useful when the space is already created.
A REST web service was implemented to link an existing space to a room or even to create the room on Matrix server.
### Service URL :
Here is the request to link a Matrix room to an existing space. It is a **POST** sent as a logged-in user (the parameters are read from the query string or from form fields), and it answers _true_:
```
curl -X POST 'http://SERVER_DOMAIN/matrix/rest/matrix/linkRoom' \
  -b '<session cookies of a space manager or platform administrator>' \
  --data-urlencode 'spaceGroupId=my_new_space' \
  --data-urlencode 'roomId=ROOM_ID' \
  --data-urlencode 'create=false'
```
  Parameters :
- spaceGroupId : the group ID of the space that we want to link. We can get it from the space URL. it is the words between the **:spaces:** and the next **/** character.
  For example : **Required** if the space URL is /portal/g/:spaces:support_team/ then the groupId is **support_team**
- roomId : **Required**, the technical ID of the room on the Matrix server if it is already created, empty to create the room
- create: **Ignored** if the parameter _roomId_ is not empty. If it has the value to _true_ if we want to create a room for the space defined by the parameter spaceGroupId. Defaults to false
  Rules :
- The caller must be a manager of the space or a platform administrator, else the answer is 403.
- The roomId must be a room of the platform's own Matrix server, `!LOCALPART:SERVER_NAME` or the stored local part `!LOCALPART` (a room version 12 id has no server part and is refused), else the answer is 400.
- A roomId already used by a space or a direct message, or a space that already has a room, gets a 409.
