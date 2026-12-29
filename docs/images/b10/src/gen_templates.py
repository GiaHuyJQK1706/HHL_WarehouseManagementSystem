"""Sinh 4 template Excel cho WMS (ID 2.10). Chạy: python3 gen_templates.py <thư mục ra>"""
import sys
from openpyxl import Workbook
from openpyxl.styles import Font, Alignment, PatternFill, Border, Side
from openpyxl.worksheet.datavalidation import DataValidation
from openpyxl.comments import Comment

OUT = sys.argv[1] if len(sys.argv) > 1 else '.'
F = 'Arial'
thin = Side(style='thin', color='808080')
BOX = Border(left=thin, right=thin, top=thin, bottom=thin)
HEAD_FILL = PatternFill('solid', fgColor='DCE6F2')
SEC_FILL = PatternFill('solid', fgColor='EDEDED')
CENTER = Alignment(horizontal='center', vertical='center', wrap_text=True)
LEFT = Alignment(horizontal='left', vertical='center', wrap_text=True)
CM = 28.3465  # point / cm

def font(size=10, bold=False, italic=False, color='000000'):
    return Font(name=F, size=size, bold=bold, italic=italic, color=color)

# ---------------------------------------------------------------- 1. INB_ImportData.xlsx
COLS = [  # (cột, tiêu đề, độ rộng, ghi chú, (kiểu validation, a, b))
    ('A', 'STT', 6, 'Số thứ tự, không bắt buộc, hệ thống không đọc', None),
    ('B', 'Tên NCC', 22, 'Bắt buộc, ≤ 50 ký tự', ('len', 1, 50)),
    ('C', 'Địa chỉ NCC', 34, 'Bắt buộc, ≤ 200 ký tự', ('len', 1, 200)),
    ('D', 'SĐT NCC', 14, 'Bắt buộc, chỉ chữ số, ≤ 11 ký tự (ô kiểu Text để giữ số 0 đầu)', ('len', 1, 11)),
    ('E', 'Email NCC', 24, 'Không bắt buộc, dạng x@y.z, ≤ 50 ký tự', ('len', 0, 50)),
    ('F', 'Vĩ độ NCC', 14, 'Bắt buộc, -90 → 90, dấu chấm thập phân', ('dec', -90, 90)),
    ('G', 'Kinh độ NCC', 14, 'Bắt buộc, -180 → 180, dấu chấm thập phân', ('dec', -180, 180)),
    ('H', 'Tên BNH', 22, 'Bắt buộc, ≤ 50 ký tự', ('len', 1, 50)),
    ('I', 'Địa chỉ BNH', 34, 'Bắt buộc, ≤ 200 ký tự', ('len', 1, 200)),
    ('J', 'SĐT BNH', 14, 'Bắt buộc, chỉ chữ số, ≤ 11 ký tự', ('len', 1, 11)),
    ('K', 'Email BNH', 24, 'Không bắt buộc, dạng x@y.z, ≤ 50 ký tự', ('len', 0, 50)),
    ('L', 'Vĩ độ BNH', 14, 'Bắt buộc, -90 → 90. Dùng để chọn kho gần nhất', ('dec', -90, 90)),
    ('M', 'Kinh độ BNH', 14, 'Bắt buộc, -180 → 180', ('dec', -180, 180)),
]
wb = Workbook(); ws = wb.active; ws.title = 'DuLieu'
for c, h, w, note, _ in COLS:
    cell = ws[f'{c}1']; cell.value = h; cell.font = font(10, True); cell.fill = HEAD_FILL
    cell.alignment = CENTER; cell.border = BOX
    cell.comment = Comment(note, 'WMS'); ws.column_dimensions[c].width = w
    for r in range(2, 1002):                 # 1.000 dòng dữ liệu, mọi ô kiểu Text
        ws[f'{c}{r}'].number_format = '@'
ws.row_dimensions[1].height = 24
ws.freeze_panes = 'A2'
for c, h, w, note, v in COLS:
    if not v: continue
    if v[0] == 'len':
        dv = DataValidation(type='textLength', operator='between', formula1=str(v[1]), formula2=str(v[2]), allow_blank=True)
        dv.error = f'{h}: tối đa {v[2]} ký tự'
    else:
        dv = DataValidation(type='decimal', operator='between', formula1=str(v[1]), formula2=str(v[2]), allow_blank=True)
        dv.error = f'{h}: từ {v[1]} đến {v[2]}'
    dv.errorTitle = 'Giá trị không hợp lệ'; dv.showErrorMessage = True; dv.errorStyle = 'warning'
    ws.add_data_validation(dv); dv.add(f'{c}2:{c}1001')
g = wb.create_sheet('HuongDan')
rows = [['HƯỚNG DẪN NHẬP FILE IMPORT ĐƠN HÀNG'], [],
        ['1. Chỉ nhập dữ liệu ở sheet "DuLieu", bắt đầu từ dòng 2. Không sửa, không đổi thứ tự dòng tiêu đề (dòng 1, cột A → M).'],
        ['2. Tối đa 1.000 dòng dữ liệu, dung lượng file ≤ 5 MB. Dòng trống hoàn toàn được bỏ qua.'],
        ['3. Chỉ cần 1 dòng lỗi thì không đơn nào được lưu. Hệ thống trả file INB_ImportError_yyyyMMdd.xlsx có cột N "Thông tin lỗi"; sửa theo cột này rồi import lại.'],
        ['4. SĐT nhập dạng chữ (giữ số 0 đầu). Tọa độ dùng dấu chấm thập phân, ví dụ 21.0285.'],
        [], ['Cột', 'Tiêu đề', 'Quy tắc']]
rows += [[c, h, note] for c, h, _, note, _ in COLS]
rows += [[], ['Ví dụ 2 dòng hợp lệ, dòng 2 là dữ liệu giả (không copy các dòng này sang sheet DuLieu nếu không muốn tạo đơn):'],
         ['1', 'Shop XYZ', '20 Hoàng Quốc Việt, Cầu Giấy, Hà Nội', '0933444555', 'xyz@shop.vn', '21.0465', '105.8008',
          'Lê Văn Cường', '10 Nghĩa Tân, Cầu Giấy, Hà Nội', '0966111222', 'cuong.le@gmail.com', '21.0450', '105.7920'],
         ['2', 'NCC Ví Dụ A', 'Số 1 đường Ví Dụ, tỉnh Không Có Thật', '0000000101', 'ncc-a@example.com', '21.0133', '105.8133',
          'BNH Ví Dụ A', 'Số 2 đường Ví Dụ, tỉnh Không Có Thật', '0000000201', 'bnh-a@example.com', '21.0362', '105.7906']]
for r in rows: g.append(r)
g['A1'].font = font(13, True); g.column_dimensions['A'].width = 8; g.column_dimensions['B'].width = 16; g.column_dimensions['C'].width = 70
for c in 'ABC': g[f'{c}8'].font = font(10, True); g[f'{c}8'].fill = HEAD_FILL
wb.active = 0
wb.save(f'{OUT}/INB_ImportData.xlsx')

# ---------------------------------------------------------------- 2. LabelTemp.xlsx (A5)
wb = Workbook(); ws = wb.active; ws.title = 'Template'
for c in 'ABCDEF': ws.column_dimensions[c].width = 10.1          # 6 cột × ~2 cm = 12 cm (A5 − lề 2 × 1,4)
H = {1: 26, 2: 22, 3: 62, 4: 6, 5: 18, 6: 18, 7: 60, 8: 18, 9: 6, 10: 18, 11: 18, 12: 46, 13: 18,
     14: 6, 15: 18, 16: 18, 17: 32, 18: 6, 19: 18, 20: 16}
for r, h in H.items(): ws.row_dimensions[r].height = h
def put(rng, val, f=None, al=LEFT, fill=None, border=True):
    first = rng.split(':')[0]
    if ':' in rng: ws.merge_cells(rng)
    c = ws[first]; c.value = val; c.font = f or font(10); c.alignment = al
    if fill: c.fill = fill
    if border:
        for row in ws[rng] if ':' in rng else [[c]]:
            for x in row: x.border = BOX
put('A1:F1', 'PHIẾU GIAO HÀNG', font(16, True), CENTER, border=False)
put('A2:F2', 'Mã đơn: ${orderCode}', font(14, True), CENTER, border=False)
put('A3:F3', '${barcode}', font(8, color='A6A6A6'), CENTER, border=False)     # vị trí ảnh Code128
put('A5:D5', 'BÊN NHẬN HÀNG', font(10, True), LEFT, SEC_FILL)
put('E5:F8', '${qr}', font(8, color='A6A6A6'), CENTER)                         # vị trí ảnh QR
put('A6', 'Tên', font(9, True)); put('B6:D6', '${receiverName}', font(11, True))
put('A7', 'Địa chỉ', font(9, True)); put('B7:D7', '${receiverAddress}', font(9))
put('A8', 'SĐT', font(9, True)); put('B8:D8', '${receiverPhone}', font(11, True))
put('A10:F10', 'NHÀ CUNG CẤP', font(10, True), LEFT, SEC_FILL)
put('A11', 'Tên', font(9, True)); put('B11:F11', '${supplierName}')
put('A12', 'Địa chỉ', font(9, True)); put('B12:F12', '${supplierAddress}', font(9))
put('A13', 'SĐT', font(9, True)); put('B13:F13', '${supplierPhone}')
put('A15:F15', 'KHO LƯU', font(10, True), LEFT, SEC_FILL)
put('A16', 'Kho', font(9, True)); put('B16:F16', '${warehouseCode} – ${warehouseName}', font(11, True))
put('A17', 'Địa chỉ', font(9, True)); put('B17:F17', '${warehouseAddress}', font(9))
put('A19:C19', 'Ngày tạo đơn: ${createdAt}', font(9), border=False)
put('D19:F19', 'Ngày in: ${printedAt}', font(9), Alignment(horizontal='right', vertical='center'), border=False)
put('A20:F20', 'Quét mã QR để mở chi tiết đơn và xác nhận giao hàng', font(8, italic=True, color='595959'), CENTER, border=False)
ps = ws.page_setup; ps.paperSize = ws.PAPERSIZE_A5; ps.orientation = 'portrait'
ps.fitToWidth = 1; ps.fitToHeight = 1; ws.sheet_properties.pageSetUpPr.fitToPage = True
m = ws.page_margins; m.top = m.bottom = 1.9 / 2.54; m.left = m.right = 1.4 / 2.54; m.header = m.footer = 0.8 / 2.54
ws.print_options.horizontalCentered = True
ws.print_area = 'A1:F20'
ws.sheet_view.showGridLines = False
wb.save(f'{OUT}/LabelTemp.xlsx')

# ---------------------------------------------------------------- 3/4. Report01.xlsx, Report02.xlsx
def report_header(ws, title, last_col, kho_line):
    ws.merge_cells(f'A1:{last_col}1'); ws['A1'] = title; ws['A1'].font = font(14, True); ws['A1'].alignment = CENTER
    ws.row_dimensions[1].height = 26
    info = [('Thống kê theo', '${periodType}'), ('Khoảng thời gian', '${from} – ${to}'), kho_line,
            ('Người xuất', '${exportedBy}'), ('Thời gian xuất', '${exportedAt}')]
    for i, (k, v) in enumerate(info, start=2):
        ws[f'A{i}'] = k; ws[f'A{i}'].font = font(10, True)
        ws.merge_cells(f'C{i}:{last_col}{i}') if last_col > 'C' else None
        ws[f'C{i}'] = v; ws[f'C{i}'].font = font(10)
        ws.merge_cells(f'A{i}:B{i}')
def hcell(ws, ref, val):
    c = ws[ref]; c.value = val; c.font = font(10, True); c.fill = HEAD_FILL; c.alignment = CENTER; c.border = BOX
def dcell(ws, ref, val, fmt=None, bold=False, fill=None, al=CENTER):
    c = ws[ref]; c.value = val; c.font = font(10, bold); c.alignment = al; c.border = BOX
    if fmt: c.number_format = fmt
    if fill: c.fill = fill

# Report01: hàng = kỳ, cột = kho (tối đa 10) + Tổng
wb = Workbook(); ws = wb.active; ws.title = 'BaoCao'
report_header(ws, 'BÁO CÁO SỐ LƯỢNG ĐƠN HÀNG VỀ KHO', 'M', ('Kho hàng', '${warehouseCodes}'))
hcell(ws, 'A8', 'STT'); hcell(ws, 'B8', '${periodHeader}'); hcell(ws, 'C8', '${whCode}'); hcell(ws, 'D8', 'Tổng')
hcell(ws, 'C9', '${whName}')
for c in 'ABD': ws.merge_cells(f'{c}8:{c}9')
dcell(ws, 'A10', '${no}'); dcell(ws, 'B10', '${period}'); dcell(ws, 'C10', '${count}', '#,##0'); dcell(ws, 'D10', '${rowTotal}', '#,##0', True)
dcell(ws, 'A11', 'Tổng', bold=True, fill=SEC_FILL); dcell(ws, 'B11', None, fill=SEC_FILL)
dcell(ws, 'C11', '${colTotal}', '#,##0', True, SEC_FILL); dcell(ws, 'D11', '${grandTotal}', '#,##0', True, SEC_FILL)
ws.column_dimensions['A'].width = 6; ws.column_dimensions['B'].width = 14
for c in 'CDEFGHIJKLM': ws.column_dimensions[c].width = 13
ws.row_dimensions[9].height = 30
ws.freeze_panes = 'C10'
ws.page_setup.paperSize = ws.PAPERSIZE_A4; ws.page_setup.orientation = 'landscape'
ws.sheet_properties.pageSetUpPr.fitToPage = True; ws.page_setup.fitToWidth = 1; ws.page_setup.fitToHeight = 0
wb.save(f'{OUT}/Report01.xlsx')

# Report02: 1 sheet mẫu, mỗi kho clone 1 sheet tên = mã kho
wb = Workbook(); ws = wb.active; ws.title = 'Template'
report_header(ws, 'BÁO CÁO HIỆU SUẤT GIAO HÀNG', 'K', ('Kho hàng', '${whCode} – ${whName}'))
for ref, v in [('A8', 'STT'), ('B8', '${periodHeader}'), ('C8', 'Giao thành công'), ('D8', 'Giao thất bại'),
               ('E8', 'Tổng lượt giao'), ('F8', 'Tỷ lệ thành công'), ('G8', 'Số lượt thất bại theo lý do')]:
    hcell(ws, ref, v)
for c in 'ABCDEF': ws.merge_cells(f'{c}8:{c}9')
ws.merge_cells('G8:K8')
for c, ld in zip('GHIJK', ['LD1', 'LD2', 'LD3', 'LD4', 'LD5']): hcell(ws, f'{c}9', '${reason.' + ld + '}')
for c in 'HIJK': ws[f'{c}8'].border = BOX
dcell(ws, 'A10', '${no}'); dcell(ws, 'B10', '${period}')
for c, k in zip('CDGHIJK', ['success', 'failed', 'ld1', 'ld2', 'ld3', 'ld4', 'ld5']): dcell(ws, f'{c}10', '${' + k + '}', '#,##0')
dcell(ws, 'E10', '${total}', '#,##0', True); dcell(ws, 'F10', '${rate}', '0.0%')
dcell(ws, 'A11', 'Tổng', bold=True, fill=SEC_FILL); dcell(ws, 'B11', None, fill=SEC_FILL)
for c in 'CDEGHIJK': dcell(ws, f'{c}11', '${sum}', '#,##0', True, SEC_FILL)
dcell(ws, 'F11', '${rate}', '0.0%', True, SEC_FILL)
ws.column_dimensions['A'].width = 6; ws.column_dimensions['B'].width = 14
for c in 'CDEF': ws.column_dimensions[c].width = 12
for c in 'GHIJK': ws.column_dimensions[c].width = 17
ws.row_dimensions[9].height = 44
ws.freeze_panes = 'C10'
ws.page_setup.paperSize = ws.PAPERSIZE_A4; ws.page_setup.orientation = 'landscape'
ws.sheet_properties.pageSetUpPr.fitToPage = True; ws.page_setup.fitToWidth = 1; ws.page_setup.fitToHeight = 0
wb.save(f'{OUT}/Report02.xlsx')
print('ok')
