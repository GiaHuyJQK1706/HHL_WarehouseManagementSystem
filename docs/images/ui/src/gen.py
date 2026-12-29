import os
OUT='/tmp/work/ui'
CSS='''
.ol th,.ol td:nth-child(5){white-space:nowrap}
*{box-sizing:border-box}body{margin:0;font-family:Inter,Arial,sans-serif;font-size:13px;color:#1f2329;background:#f2f3f5}
.hdr{height:52px;background:#1d3557;color:#fff;display:flex;align-items:center;padding:0 20px;gap:28px}
.hdr .logo{font-weight:700;font-size:16px}.hdr .m{opacity:.75}.hdr .m.on{opacity:1;border-bottom:2px solid #fff;padding-bottom:14px;margin-top:16px}
.hdr .r{margin-left:auto;display:flex;gap:14px;align-items:center}.pill{background:#2f4b73;padding:4px 10px;border-radius:12px}
.page{padding:18px 22px}.title{font-size:18px;font-weight:700;margin:0 0 12px}
.card{background:#fff;border:1px solid #e4e6ea;border-radius:8px;padding:14px 16px;margin-bottom:14px}
.card h3{margin:0 0 10px;font-size:14px}
.row{display:flex;gap:14px;align-items:flex-end;flex-wrap:wrap}
.f{display:flex;flex-direction:column;gap:4px}.f label{font-size:12px;color:#4e5969}.req{color:#d03050}
.in{height:32px;border:1px solid #c9cdd4;border-radius:4px;padding:6px 9px;background:#fff;color:#86909c;display:flex;align-items:center;justify-content:space-between}
.in.v{color:#1f2329}.in.err{border-color:#d03050}.emsg{color:#d03050;font-size:11.5px;white-space:nowrap}
.btn{height:32px;padding:0 14px;border-radius:4px;border:1px solid #c9cdd4;background:#fff;display:inline-flex;align-items:center;gap:6px;font-weight:500}
.btn.p{background:#2b6cb0;border-color:#2b6cb0;color:#fff}.btn.g{background:#2f855a;border-color:#2f855a;color:#fff}.btn.o{background:#dd6b20;border-color:#dd6b20;color:#fff}.btn.dis{opacity:.45}
table{border-collapse:collapse;width:100%;font-size:12px}th{background:#f7f8fa;text-align:left;font-weight:600;color:#4e5969}
th,td{border-bottom:1px solid #edeef0;padding:7px 8px;vertical-align:top}td a{color:#2b6cb0;text-decoration:underline;white-space:nowrap}
.tag{padding:2px 8px;border-radius:10px;font-size:11.5px;font-weight:600;white-space:nowrap}
.s0{background:#e8f0fe;color:#1a56b0}.s1{background:#eef2f7;color:#475569}.s2{background:#e6f6ec;color:#22863a}.s3{background:#fdecec;color:#c53030}.s4{background:#fff4e5;color:#b7791f}
.n{display:inline-flex;width:18px;height:18px;border-radius:50%;background:#e53e3e;color:#fff;font-size:10.5px;font-weight:700;align-items:center;justify-content:center;margin-right:4px;flex:none}
.pg{display:flex;justify-content:flex-end;gap:6px;margin-top:10px;align-items:center;color:#4e5969}.pg span.b{border:1px solid #c9cdd4;border-radius:4px;padding:3px 9px;background:#fff}.pg span.on{background:#2b6cb0;color:#fff;border-color:#2b6cb0}
.grid2{display:grid;grid-template-columns:1fr 1fr;gap:14px}.grid3{display:grid;grid-template-columns:repeat(3,1fr);gap:10px 18px}
.kv{display:grid;grid-template-columns:140px 1fr;gap:6px 10px;font-size:12.5px}.kv b{color:#4e5969;font-weight:500}
.mask{position:fixed;inset:0;background:rgba(15,23,42,.45);display:flex;align-items:center;justify-content:center}
.dlg{background:#fff;border-radius:8px;width:520px;box-shadow:0 10px 30px rgba(0,0,0,.25)}.dlg .dh{padding:14px 18px;border-bottom:1px solid #eee;font-weight:700;font-size:15px;display:flex;justify-content:space-between}
.dlg .db{padding:16px 18px}.dlg .df{padding:12px 18px;border-top:1px solid #eee;display:flex;justify-content:flex-end;gap:8px}
.chip{background:#eef2f7;border-radius:3px;padding:1px 6px;margin-right:4px;color:#1f2329;font-size:12px}
.note{font-size:11.5px;color:#86909c}.drop{border:1.5px dashed #c9cdd4;border-radius:6px;padding:22px;text-align:center;color:#4e5969;background:#fafbfc}
.tabs{display:flex;gap:22px;border-bottom:1px solid #e4e6ea;margin-bottom:14px}.tabs div{padding:8px 2px;color:#4e5969}.tabs .on{color:#2b6cb0;border-bottom:2px solid #2b6cb0;font-weight:600}
.radio{display:flex;gap:18px}.radio span{display:flex;align-items:center;gap:6px}.rb{width:14px;height:14px;border-radius:50%;border:1.5px solid #86909c;display:inline-block}.rb.on{border:4px solid #2b6cb0}
.cb{width:14px;height:14px;border:1.5px solid #86909c;border-radius:3px;display:inline-block}.cb.on{background:#2b6cb0;border-color:#2b6cb0}
.alert{border-radius:6px;padding:10px 12px;font-size:12.5px}.alert.e{background:#fdecec;color:#9b2c2c}.alert.s{background:#e6f6ec;color:#22543d}
'''
def N(i): return f'<span class="n">{i}</span>'
def hdr(active):
    m=''.join(f'<span class="m{" on" if x==active else ""}">{x}</span>' for x in ['Đơn hàng','Báo cáo'])
    return f'<div class="hdr"><span class="logo">WMS · Quản lý kho</span>{m}<div class="r"><span class="pill">Kho: K-TTT</span><span>user01 – Nhân viên kho 01</span><span class="btn" style="height:28px;background:transparent;color:#fff;border-color:#6b84a8">Đăng xuất</span></div></div>'
def fld(n,label,val='',req=False,w=200,v=False,err=None,suffix=''):
    r='<span class="req">*</span>' if req else ''
    e=f'<span class="emsg">{err}</span>' if err else ''
    return f'<div class="f" style="width:{w}px"><label>{N(n) if n else ""}{label} {r}</label><div class="in{" v" if v else ""}{" err" if err else ""}"><span>{val}</span><span>{suffix}</span></div>{e}</div>'
def page(name,body,h):
    open(f'{OUT}/{name}.html','w',encoding='utf8').write(f'<!DOCTYPE html><html><head><meta charset="utf-8"><style>{CSS}</style></head><body style="min-height:{h}px">{body}</body></html>')

# SCR-01 Login
page('scr01',f'''<div style="height:640px;display:flex;align-items:center;justify-content:center;background:linear-gradient(135deg,#1d3557,#457b9d)">
<div class="card" style="width:400px;padding:28px 30px"><div style="text-align:center;font-size:20px;font-weight:700;margin-bottom:4px">WMS · Quản lý kho</div>
<div style="text-align:center;color:#86909c;margin-bottom:18px">Đăng nhập hệ thống</div>
<div class="alert e" style="margin-bottom:12px">{N(5)}SYSS-2001: Thông tin đăng nhập chưa chính xác</div>
<div style="display:flex;flex-direction:column;gap:12px">
{fld(1,'Tên tài khoản','user01',True,340,True)}
{fld(2,'Mật khẩu','••••••••',True,340,True,suffix='👁')}
{fld(3,'Mã kho','K-TTT',True,340,True)}
<span class="btn p" style="justify-content:center;width:340px">{N(4)}Đăng nhập</span></div></div></div>''',640)

# SCR-02 List
rows=[('DH-261130-00012','30/11/2026 15:02','s0','0 · Đơn hàng mới','','','NCC Ví Dụ C','Số 5 đường Ví Dụ<br>0000000103 · ncc-c@example.com','BNH Ví Dụ C','Số 6 đường Ví Dụ<br>0000000203 · bnh-c@example.com','','','0',''),
('DH-261130-00003','30/11/2026 09:15','s1','1 · Lưu kho','K-TTT','Kho Tôn Thất Thuyết','NCC Ví Dụ E','Số 9 đường Ví Dụ<br>0000000105','BNH Ví Dụ E','Số 10 đường Ví Dụ<br>0000000205','30/11/2026 09:20','','0',''),
('DH-261129-00041','29/11/2026 16:40','s3','3 · Giao thất bại','K-ND','Kho Nghĩa Đô','NCC Ví Dụ A','Số 1 đường Ví Dụ<br>0000000101','BNH Ví Dụ A','Số 2 đường Ví Dụ<br>0000000201','29/11/2026 17:00','30/11/2026 10:05','2',''),
('DH-261128-00007','28/11/2026 08:30','s2','2 · Giao thành công','K-LH','Kho Láng Hạ','NCC Ví Dụ F','Số 11 đường Ví Dụ<br>0000000106','BNH Ví Dụ F','Số 12 đường Ví Dụ<br>0000000206','28/11/2026 08:40','29/11/2026 14:10','0',''),
('DH-261125-00002','25/11/2026 10:00','s4','4 · Hoàn hàng','K-MD','Kho Miếu Đầm','NCC Ví Dụ G','Số 13 đường Ví Dụ<br>0000000107','BNH Ví Dụ G','Số 14 đường Ví Dụ<br>0000000207','25/11/2026 10:20','28/11/2026 09:00','3','29/11/2026 10:00')]
tr=''
for i,r in enumerate(rows):
    tr+=f'<tr><td><span class="cb{" on" if i in (1,2) else ""}"{' style="background:#e5e7eb;border-color:#c9cdd4"' if i in (0,3,4) else ""}></span></td><td><a>{r[0]}</a></td><td>{r[1]}</td><td><span class="tag {r[2]}">{r[3]}</span></td><td>{r[4]}</td><td>{r[5]}</td><td><b>{r[6]}</b><br>{r[7]}</td><td><b>{r[8]}</b><br>{r[9]}</td><td>{r[10]}</td><td>{r[11]}</td><td style="text-align:center">{r[12]}</td><td>{r[13]}</td></tr>'
page('scr02',f'''{hdr('Đơn hàng')}<div class="page"><div class="title">Danh sách đơn hàng</div>
<div class="card"><div class="row">
{fld(1,'Mã đơn hàng','DH-2611',w=190,v=True)}{fld(2,'SĐT NCC / BNH','',w=170)}
<div class="f" style="width:250px"><label>{N(3)}Trạng thái</label><div class="in v"><span><span class="chip">0 · Mới</span><span class="chip">3 · Thất bại</span></span><span>▾</span></div></div>
<div class="f" style="width:260px"><label>{N(4)}Mã kho</label><div class="in v"><span><span class="chip">K-TTT</span><span class="chip">K-ND</span><span class="chip">+2</span></span><span>▾</span></div></div>
<span class="btn p">{N(5)}Tìm kiếm</span><span class="btn">{N(6)}Xóa điều kiện</span></div></div>
<div class="card"><div class="row" style="margin-bottom:10px;align-items:center">
<span class="btn g">{N(7)}+ Tạo đơn</span><span class="btn">{N(8)}Import</span><span class="btn o">{N(9)}Điều phối</span><span class="btn">{N(10)}Xuất nhãn (2/10)</span>
<span style="margin-left:auto;color:#4e5969">Tổng: 128 đơn</span></div>
<table class="ol"><tr><th>{N(11)}</th><th>{N(12)}Mã đơn</th><th>Ngày tạo</th><th>Trạng thái</th><th>Mã kho</th><th>Tên kho</th><th>Nhà cung cấp</th><th>Bên nhận hàng</th><th>Ngày lưu kho</th><th>Ngày giao</th><th>Số lần<br>thất bại</th><th>Ngày hoàn</th></tr>{tr}</table>
<div class="pg">{N(13)}<span>10 / trang</span><span class="b">‹</span><span class="b on">1</span><span class="b">2</span><span class="b">3</span><span>…</span><span class="b">13</span><span class="b">›</span></div></div></div>''',760)

# DLG-01 dispatch on list (small)
page('dlg01',f'''<div style="height:300px;background:#64748b;display:flex;align-items:center;justify-content:center;gap:24px">
<div class="dlg" style="width:420px"><div class="dh">Điều phối đơn hàng <span>✕</span></div><div class="db">Hệ thống sẽ xếp tối đa 100 đơn "Đơn hàng mới" (cũ nhất trước) về kho còn trống gần bên nhận nhất. Tiếp tục?</div><div class="df"><span class="btn">Hủy</span><span class="btn o">{N(1)}Chạy điều phối</span></div></div>
<div class="dlg" style="width:380px"><div class="dh">Kết quả điều phối <span>✕</span></div><div class="db"><div class="alert s">{N(2)}SYSS-0001: Đã xếp kho 87/100 đơn.<br>13 đơn chưa có kho trống, giữ trạng thái Đơn hàng mới.</div></div><div class="df"><span class="btn p">Đóng</span></div></div></div>''',300)

# SCR-03 Create
def party(base,title,err=False):
    return f'''<div class="card"><h3>{title}</h3><div style="display:flex;flex-direction:column;gap:10px">
{fld(base,'Tên','NCC Ví Dụ C' if base==1 else 'BNH Ví Dụ C',True,514,True)}
{fld(base+1,'Địa chỉ','Số 5 đường Ví Dụ, tỉnh Không Có Thật' if base==1 else 'Số 6 đường Ví Dụ, tỉnh Không Có Thật',True,514,True)}
<div class="row" style="align-items:flex-start">{fld(base+2,'Số điện thoại','00000a0103' if err else ('0000000103' if base==1 else '0000000203'),True,250,True,'SYSS-0004: Chuỗi chỉ bao gồm số' if err else None)}{fld(base+3,'Email','ncc-c@example.com' if base==1 else '',False,250,base==1)}</div>
<div class="row" style="align-items:flex-start">{fld(base+4,'Vĩ độ','21.0133' if base==1 else '21.0362',True,250,True)}{fld(base+5,'Kinh độ','105.8133' if base==1 else '105.7906',True,250,True)}</div></div></div>'''
page('scr03',f'''{hdr('Đơn hàng')}<div class="page"><div class="title">Tạo đơn hàng</div>
<div class="note" style="margin:-6px 0 10px">Mã đơn, ngày tạo và trạng thái "0 · Đơn hàng mới" do hệ thống tự sinh khi lưu. (<span class="req">*</span>) bắt buộc nhập.</div>
<div class="grid2">{party(1,'Thông tin nhà cung cấp (NCC)',True)}{party(7,'Thông tin bên nhận hàng (BNH)')}</div>
<div class="row" style="justify-content:flex-end"><span class="btn">{N(13)}Hủy</span><span class="btn p">{N(14)}Lưu đơn hàng</span></div></div>''',620)

# POP-01 Import
page('pop01',f'''<div style="height:520px;background:#64748b;display:flex;align-items:center;justify-content:center">
<div class="dlg" style="width:560px"><div class="dh">Import đơn hàng <span>✕</span></div><div class="db" style="display:flex;flex-direction:column;gap:12px">
<div>{N(1)}<a style="color:#2b6cb0;text-decoration:underline">Tải file mẫu INB_ImportData.xlsx</a></div>
<div class="drop">{N(2)}Kéo thả hoặc <b style="color:#2b6cb0">chọn file</b><br><span class="note">Chỉ nhận .xlsx, tối đa 5 MB, tối đa 1.000 dòng</span><div style="margin-top:8px" class="chip">don_hang_30_11.xlsx · 48 KB</div></div>
<div class="alert e">{N(4)}SYSS-0002: File có 3/250 dòng lỗi. Không đơn nào được lưu.<br>Đã tải về <b>INB_ImportError_20261130.xlsx</b> (cột "Thông tin lỗi").</div>
<div class="alert s">{N(5)}SYSS-0001: Import thành công 250 đơn hàng.</div>
</div><div class="df"><span class="btn">Đóng</span><span class="btn p">{N(3)}Import</span></div></div></div>''',520)

# SCR-04 Detail
hist=[('30/11/2026 10:05','s3','3 · Giao thất bại','K-ND','LD1 – Khách hàng vắng, hẹn giao sau','user01'),('29/11/2026 17:00','s3','3 · Giao thất bại','K-ND','LD2 – Không liên hệ được với khách hàng','user01'),('29/11/2026 17:00','s1','1 · Lưu kho','K-ND','','system'),('29/11/2026 16:40','s0','0 · Đơn hàng mới','','','user01')]
ht=''.join(f'<tr><td>{a}</td><td><span class="tag {b}">{c}</span></td><td>{d}</td><td>{e}</td><td>{f}</td></tr>' for a,b,c,d,e,f in hist)
page('scr04',f'''{hdr('Đơn hàng')}<div class="page"><div class="row" style="align-items:center;margin-bottom:12px"><span class="btn">{N(1)}‹ Quay lại</span><div class="title" style="margin:0">Chi tiết đơn hàng <span style="color:#2b6cb0">DH-261129-00041</span></div><span class="tag s3" style="font-size:13px">3 · Giao thất bại</span><span class="btn p" style="margin-left:auto">{N(2)}Xác nhận giao hàng</span></div>
<div class="grid2"><div class="card"><h3>{N(3)}Thông tin đơn hàng</h3><div class="kv"><b>Mã đơn hàng</b><span>DH-261129-00041</span><b>Ngày tạo đơn</b><span>29/11/2026 16:40:12</span><b>Trạng thái</b><span>3 · Giao thất bại</span><b>Ngày giao hàng</b><span>30/11/2026 10:05:33</span><b>Số lần thất bại</b><span>2</span><b>Ngày hoàn hàng</b><span>–</span></div></div>
<div class="card"><h3>{N(4)}Thông tin lưu kho</h3><div class="kv"><b>Mã kho</b><span>K-ND</span><b>Tên kho</b><span>Kho Nghĩa Đô</span><b>Địa chỉ kho</b><span>Số 29, đường Nghĩa Đô, phường Nghĩa Đô, quận Cầu Giấy, Hà Nội</span><b>Ngày lưu kho</b><span>29/11/2026 17:00:02</span></div></div>
<div class="card"><h3>{N(5)}Nhà cung cấp</h3><div class="kv"><b>Tên</b><span>NCC Ví Dụ A</span><b>Địa chỉ</b><span>Số 1 đường Ví Dụ, tỉnh Không Có Thật</span><b>Số điện thoại</b><span>0000000101</span><b>Email</b><span>ncc-a@example.com</span></div></div>
<div class="card"><h3>{N(6)}Bên nhận hàng</h3><div class="kv"><b>Tên</b><span>BNH Ví Dụ A</span><b>Địa chỉ</b><span>Số 2 đường Ví Dụ, tỉnh Không Có Thật</span><b>Số điện thoại</b><span>0000000201</span><b>Email</b><span>bnh-a@example.com</span></div></div></div>
<div class="card"><h3>{N(7)}Lịch sử đơn hàng (mới nhất trước)</h3><table><tr><th>Thời gian</th><th>Trạng thái</th><th>Mã kho</th><th>Lý do giao thất bại</th><th>Người thực hiện</th></tr>{ht}</table></div></div>''',820)

# POP-02 Delivery
page('pop02',f'''<div style="height:440px;background:#64748b;display:flex;align-items:center;justify-content:center;gap:24px">
<div class="dlg" style="width:470px"><div class="dh">Xác nhận giao hàng <span>✕</span></div><div class="db" style="display:flex;flex-direction:column;gap:14px">
<div class="kv"><b>Mã đơn hàng</b><span>DH-261129-00041</span><b>{N(1)}Ngày giờ hiện tại</b><span>30/11/2026 16:45:10</span></div>
<div class="f"><label>{N(2)}Kết quả giao hàng <span class="req">*</span></label><div class="radio"><span><i class="rb"></i>Giao hàng thành công</span><span><i class="rb on"></i>Giao hàng thất bại</span></div></div>
<div class="f"><label>{N(3)}Lý do giao thất bại <span class="req">*</span></label><div class="in v" style="width:420px"><span>LD1 – Khách hàng vắng, hẹn giao sau</span><span>▾</span></div></div>
</div><div class="df"><span class="btn">{N(5)}Hủy</span><span class="btn p">{N(4)}Xác nhận</span></div></div>
<div class="dlg" style="width:360px"><div class="dh">Xác nhận</div><div class="db">{N(6)}Xác nhận giao hàng thất bại?</div><div class="df"><span class="btn">Không</span><span class="btn p">Đồng ý</span></div></div></div>''',440)

# SCR-05 Report
page('scr05',f'''{hdr('Báo cáo')}<div class="page"><div class="title">Báo cáo thống kê</div><div class="card">
<div class="tabs"><div class="on">{N(1)}Report01 · Số lượng đơn về kho</div><div>Report02 · Hiệu suất giao hàng</div></div>
<div style="display:flex;flex-direction:column;gap:14px">
<div class="f"><label>{N(2)}Thống kê theo <span class="req">*</span></label><div class="radio"><span><i class="rb on"></i>Ngày</span><span><i class="rb"></i>Tháng</span></div></div>
<div class="row" style="align-items:flex-start">{fld(3,'Từ ngày','01/11/2026',True,200,True,suffix='📅')}{fld(4,'Đến ngày','30/11/2026',True,200,True,'SYSS-0010: Giá trị vượt quá quy định 15 ngày',suffix='📅')}</div>
<div class="f" style="width:640px"><label>{N(5)}Kho hàng (tối đa 10) <span class="req">*</span></label><div class="in v"><span><span class="chip">K-TTT ✕</span><span class="chip">K-ND ✕</span><span class="chip">K-LH ✕</span><span class="chip">K-MD ✕</span></span><span>4/10 ▾</span></div></div>
<div class="row"><span class="btn g">{N(6)}Xuất Excel</span><span class="btn">{N(7)}Xóa điều kiện</span></div>
<div class="note">Report01 → Report01_yyyyMMddHHmmss.xlsx, sheet "BaoCao" · Report02 → Report02_yyyyMMddHHmmss.xlsx, mỗi kho 1 sheet (tên = mã kho)</div>
</div></div></div>''',560)
