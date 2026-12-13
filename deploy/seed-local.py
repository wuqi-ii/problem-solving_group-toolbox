"""Populate local Toolbox using its normal API. Run with Python 3 and requests."""
import argparse
import secrets
from datetime import datetime, timedelta, timezone
from pathlib import Path

import requests

parser = argparse.ArgumentParser()
parser.add_argument("--port", type=int, default=8088)
args = parser.parse_args()
base = f"http://127.0.0.1:{args.port}/api/v1"
session = requests.Session()
session.trust_env = False
password_file = Path(__file__).with_name(".env.demo-password")
if not password_file.exists():
    with password_file.open("x", encoding="utf8") as out:
        out.write(secrets.token_hex(6))
password = password_file.read_text(encoding="utf8").strip()
accounts = ["leader", "review", "member", "editor", "design", "dev", "qa", "writer", "new"]
names = ["林知远", "许清禾", "陈可", "沈乐", "方言", "苏航", "周宁", "程墨", "唐果"]
users = []


def api(who, path, data=None, files=None, method=None):
    headers = {"Authorization": "Bearer " + users[who]["accessToken"]} if who is not None else {}
    response = session.request(method or ("GET" if data is None and not files else "POST"), base + path,
                               headers=headers, json=data, files=files, timeout=20, allow_redirects=False)
    if response.status_code >= 400:
        raise RuntimeError(path, response.status_code, response.json()["message"])
    return response.json()["data"]


def uid(i):
    return users[i]["user"]["id"]


def sign_in(role, name):
    credentials = dict(account="demo_" + role, password=password)
    try:
        return api(None, "/auth/login", credentials)
    except RuntimeError as error:
        if error.args[1] != 401:
            raise
    return api(None, "/auth/register", dict(**credentials, nickname=name))


def upload(name, text):
    return {"file": (name, text.encode("utf8"), "text/plain")}


def populate(index, project, topics):
    groups = api(0, "/groups")
    name = "演示 · " + project
    group = next((g for g in groups if g["name"] == name and g["leaderId"] == uid(0)), None)
    if not group:
        group = api(0, "/groups", dict(name=name, description=descriptions[index]))
    root = "/groups/" + group["id"]
    members = {m["userId"]: m for m in api(0, root + "/members")}
    missing = [i for i in range(1, 8) if uid(i) not in members]
    if missing:
        invite = api(0, root + "/invitations", {"validHours": 72})
        for i in missing:
            api(i, "/groups/join", {"code": invite["code"]})
    for i, permission in [(1, "TASK_REVIEW"), (3, "TASK_CREATE"), (3, "GROUP_ANNOUNCE"), (3, "FILE_MANAGE")]:
        if permission not in members.get(uid(i), {}).get("permissions", []):
            api(0, root + "/members/" + uid(i) + "/permissions", dict(permission=permission))

    folders = {f["name"]: f["id"] for f in api(0, root + "/file-folders")}
    docs = {f["name"]: f["id"] for f in api(0, root + "/files")}
    existing = {t["title"]: t for t in api(0, root + "/tasks")}
    for channel in ["announcements", "discussions"]:
        messages = {p["content"] for p in api(0, root + "/" + channel)}
        for j, topic in enumerate(topics):
            lines = [f"本轮重点是{topic}，请将复现步骤写入任务说明，周五集中验收。"] if channel == "announcements" else [
                f"{topic}的原型已经更新，大家试一下窄屏下的操作。",
                f"我在手机上试了{topic}，长标题会换行，建议保留两行。",
                f"{topic}还缺空数据的示例，我来补。",
                f"已补好{topic}的空状态，麻烦再确认返回路径。"]
            for n, line in enumerate(lines):
                if line not in messages:
                    api(0 if channel == "announcements" else 2 + (j+n)%6, root + "/" + channel, dict(content=line))
    for j, topic in enumerate(topics):
        if topic not in folders:
            folders[topic] = api(0, root + "/file-folders", dict(name=topic))["id"]
        for k, kind in enumerate(["需求说明", "测试记录", "验收清单"]):
            filename = f"{topic}-{kind}.txt"
            if filename not in docs:
                form = upload(filename, f"{project} · {topic} · {kind}\n正常流程：进入{topic}，保存后刷新确认结果。\n异常流程：空值时提示补充信息，保留输入。\n测试设备：桌面端和手机。")
                form["folderId"] = (None, folders[topic])
                docs[filename] = api(0, root + "/files", files=form)["id"]
        for k, action in enumerate(assignments[index][j].split("|")):
            title = action
            description = brief(index, j, k, topic, action)
            shared = k == 5
            people = [2, 4, 5] if k >= 4 else [2 + (j+k+index)%6]
            if title in existing:
                continue
            due = datetime.now(timezone.utc) + timedelta(days=1+j*2+k)
            task = api(0, root + "/tasks", dict(title=title, description=description,
                priority=["HIGH","URGENT","NORMAL","LOW"][k%4], dueAt=due.isoformat(),
                deliveryMode="COLLABORATIVE" if shared else "INDIVIDUAL",
                coordinatorId=uid(2) if shared else None, assigneeIds=[uid(i) for i in people],
                attachmentFileId=docs[topic+"-需求说明.txt"]))
            path = "/tasks/" + task["id"]
            api(2, path+"/comments", dict(content="提交时需要附上过程材料吗？"))
            api(0, path+"/comments", dict(content=f"需要，{criteria[k]}"))
            if k == 0:
                if j == 3:
                    api(0, path+"/cancel", {})
                continue
            for n, person in enumerate(people):
                if n == 2 and (k == 4 or j%2 == 0):
                    break
                content = evidence(index, j, k, n, action)
                result = api(person, path+"/submissions", dict(content=content, attachmentFileId=docs[topic+"-测试记录.txt"]))
                if k in (2, 3):
                    passed = k == 3
                    api(1, path+"/reviews", dict(submissionId=result["latestSubmission"]["id"],
                        decision="APPROVED" if passed else "CHANGES_REQUESTED",
                        comment=feedback(passed)))
                    if not passed and j%2:
                        api(person, path+"/submissions", dict(content=content+revision))
            if shared and j%2:
                api(2, path+"/submissions", dict(content=final_text(action),finalDelivery=True))
    print(name, len(api(0, root+"/tasks")), "tasks", len(api(0, root+"/files")), "files")


for role, name in zip(accounts, names):
    users.append(sign_in(role, name))
descriptions = [
    "课程设计 · 以校园交易为案例，从需求访谈到期末答辩",
    "分组实验 · 以阅览室座位为例，练习建模、SQL、事务和索引",
    "团队开发 · 共同完成活动管理网站的前后端开发、联调与交付",
]
projects = [
    ("软件工程 · 课程设计第 3 组", ["商品发布", "搜索筛选", "收藏夹", "交易评价"]),
    ("数据库原理 · 实验第 2 组", ["选座地图", "预约签到", "取消预约", "违约记录"]),
    ("Web 开发 · 期末项目组", ["活动报名", "名额管理", "二维码签到", "活动反馈"]),
]
# 每行对应一次课程作业，最后两项分别使用个人提交和小组汇总。
assignments = [
    [
        "拟定校园交易访谈提纲|整理三份卖家访谈纪要|绘制商品发布用例图|确认第一版需求范围|各自撰写一条用户故事|合写课程项目开题报告",
        "列出检索功能验收条件|绘制搜索与筛选活动图|制作筛选面板交互原型|整理需求追踪矩阵|独立评审同学的原型|合并需求规格说明书",
        "梳理收藏与取消收藏的状态|设计收藏模块类图|绘制重复收藏时序图|核对接口字段与返回值|每人提交一条边界用例|完成系统设计文档评审稿",
        "准备评价功能课堂演示脚本|复现重复评价缺陷|补录验收测试视频|归档迭代记录与版本号|提交个人分工与反思|整合期末答辩 PPT",
    ], [
        "收集阅览室座位样例数据|绘制楼层与座位 E-R 图|检查座位表第三范式|提交建表脚本与字段字典|独立编写空闲座位查询|合并实验一概念设计报告",
        "明确签到时间窗口|编写预约与签到联表查询|实现重复签到唯一约束|核对签到样例数据|各自解释一次查询执行计划|整理实验二 SQL 演示脚本",
        "设计取消预约事务边界|编写释放座位的事务脚本|模拟两人同时抢座|记录事务回滚前后数据|独立比较两种隔离级别|合写并发控制实验报告",
        "讨论违约历史保留周期|创建月度违约统计视图|比较增加索引前后的耗时|归档备份与恢复脚本|提交个人慢查询优化记录|准备数据库课程现场答辩",
    ], [
        "敲定活动报名表单字段|实现报名接口与参数校验|完成报名页移动端适配|合并报名模块开发分支|每人提交一条接口测试|联调前后端并录制报名演示",
        "讨论候补名单递补规则|实现剩余名额实时显示|修复最后一个名额超卖问题|整理并发报名压测结果|各自评审一次合并请求|发布名额管理迭代版本",
        "确定签到码过期策略|实现签到码生成接口|开发扫码失败重试页面|核查签到接口权限|提交不同设备的扫码实测|完成签到模块集成测试",
        "设计活动满意度问卷|实现匿名反馈提交接口|绘制问卷结果统计图|检查公开页面隐私字段|独立提交代码走读笔记|整合部署指南与结课演示视频",
    ],
]
criteria = [
    "列出待确认的问题和建议方案。", "附上可复核的样例与操作过程。",
    "说明关键设计选择，附上验证依据。", "标明版本、材料位置及复核结果。",
    "每人独立说明自己的思路和结论，单独提交。", "分工完成初稿、示例和复核，由汇总人提交最终版。",
]
cases = [
    ["图片上传失败时保留草稿", "多个筛选条件同时生效", "同一商品重复收藏", "同一笔订单只能评价一次"],
    ["不同楼层存在同号座位", "同一预约重复签到", "两名读者同时请求同一座位", "跨月统计时按违约时间分组"],
    ["重复点击报名按钮", "两人同时争抢最后一个名额", "签到码过期后重新扫码", "匿名反馈不返回用户标识"],
]
revision = " 已补充第二个对照样例和对应结果，差异标在附录中。"


def brief(index, j, k, topic, action):
    return f"第{j+1}阶段 · {topic}。{action}，结合「{cases[index][j]}」这个场景。{criteria[k]}"


def evidence(index, j, k, n, action):
    part = ["初稿", "案例补充", "复核记录"][n] if k == 5 else ["个人记录", "对照分析", "补充说明"][n]
    return f"{action}（{part}）已完成。重点核对了「{cases[index][j]}」。" + [
        "已整理待确认事项。", "附有操作过程和一组样例。", "目前只列了第一组结果。",
        "已按第 1 版材料逐项复核，过程见附件。", ["我从正常操作入手，记录了输入和预期结果。", "我重点检查了异常情况下的数据变化。", "补充了边界情况。"][n],
        ["已完成主体结构。", "已补入案例和说明。", "已复核内容与案例的一致性。"][n],
    ][k]


def feedback(passed):
    return "版本和复核记录都齐了，可以归档。" if passed else "只有一组结果，麻烦再补一个对照样例，标出差异。"


def final_text(action):
    return f"{action}：已合并三人材料，统一了示例编号，并按复核意见修改了最终稿。"


for index, (project, topics) in enumerate(projects):
    populate(index, project, topics)
